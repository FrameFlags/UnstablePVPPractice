package com.frameflags.unstablepvppractice.primebot.simulation;

import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Runs a scheduled duel batch through the real engine.
 *
 * <p>The runner is driven by {@link ScenarioService}'s permanent listeners. It
 * spawns one duel at a time, stops at the end of the first tick where either
 * bot has no health left (or at {@code maxTicks}), records one summary line,
 * removes both bots, and moves to the next plan.
 *
 * <p>There is no per-tick trace here. Exact-tick replay belongs to
 * {@link ScenarioRunner}; this runner exists to produce a score, and Phase 26
 * adds the full recorder.
 */
public final class DuelRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    /** The scenario convention: enough health to observe a rotation, not a one-hit test. */
    private static final float START_HEALTH = 20.0f;
    private static final double SIDE_OFFSET = 2.5;
    /** Wider than the arena and the 12-block loot scan, so a batch never inherits drops. */
    private static final double LOOT_CLEAR_RADIUS = 14.0;
    private static final int MIN_TICKS = 10;
    private static final int MAX_TICKS = 6000;

    private final MinecraftServer server;
    private final PrimeBotManager manager;
    private final ServerWorld world;
    private final Vec3d origin;
    private final List<DuelBatch.DuelPlan> plans;
    private final int maxTicks;
    private final String namePrefix;
    private final boolean buildArena;
    private final Path outputPath;

    private final List<DuelResult> results = new ArrayList<>();
    private DuelBatch.DuelPlan current;
    private PrimeBotPlayerEntity firstBot;
    private PrimeBotPlayerEntity secondBot;
    private ServerPlayerEntity firstEntity;
    private ServerPlayerEntity secondEntity;
    private int firstHits;
    private int secondHits;
    private int relativeTick;
    private int nextIndex;
    private boolean done;
    private String failure;
    private Runnable onComplete;

    public DuelRunner(MinecraftServer server,
                      PrimeBotManager manager,
                      ServerWorld world,
                      Vec3d origin,
                      List<DuelBatch.DuelPlan> plans,
                      int maxTicks,
                      String namePrefix,
                      boolean buildArena,
                      Path outputPath) {
        this.server = server;
        this.manager = manager;
        this.world = world;
        this.origin = origin;
        this.plans = List.copyOf(plans);
        if (this.plans.isEmpty()) {
            throw new IllegalArgumentException("duel batch needs at least one plan");
        }
        if (maxTicks < MIN_TICKS || maxTicks > MAX_TICKS) {
            throw new IllegalArgumentException(
                    "duel maxTicks must be " + MIN_TICKS + ".." + MAX_TICKS + ": " + maxTicks);
        }
        if (namePrefix == null || !namePrefix.matches("[A-Za-z0-9_]{1,10}")) {
            throw new IllegalArgumentException("duel name prefix is invalid: " + namePrefix);
        }
        this.maxTicks = maxTicks;
        this.namePrefix = namePrefix;
        this.buildArena = buildArena;
        this.outputPath = outputPath;
    }

    public void onComplete(Runnable callback) {
        this.onComplete = callback;
    }

    public boolean belongsTo(MinecraftServer candidate) {
        return candidate == server;
    }

    public boolean isDone() {
        return done;
    }

    public List<DuelResult> results() {
        return List.copyOf(results);
    }

    public String failure() {
        return failure;
    }

    public String currentPlanId() {
        return current == null ? null : current.id();
    }

    // ── Hooks ───────────────────────────────────────────────────────────

    public void onEndTick() {
        if (done) {
            return;
        }
        if (failure != null) {
            finishBatch();
            return;
        }
        if (current == null) {
            // Same phase rule as scenarios: a duel must not depend on when the
            // batch happened to start relative to the perception schedule.
            if (Math.floorMod(server.getTicks(), ScenarioService.START_PHASE_TICKS) != 0) {
                return;
            }
            spawnNext();
            return;
        }
        if (firstHealth() <= 0.0f || secondHealth() <= 0.0f
                || relativeTick >= maxTicks) {
            finishCurrent();
            return;
        }
        relativeTick++;
    }

    public void onDamage(LivingEntity entity, DamageSource source,
                         float baseTaken, float taken, boolean blocked) {
        if (current == null || relativeTick < 1 || taken <= 0.0f) {
            return;
        }
        if (entity == firstEntity && source.getAttacker() == secondEntity) {
            secondHits++;
        } else if (entity == secondEntity && source.getAttacker() == firstEntity) {
            firstHits++;
        }
    }

    // ── Spawn ───────────────────────────────────────────────────────────

    private void spawnNext() {
        current = plans.get(nextIndex++);
        clearDroppedLoot();
        // The arena is rebuilt before every fight in the batch. Crystal and
        // anchor blasts eat the floor, and a reused arena turns every
        // later fight into a cratered blind stalemate.
        if (buildArena) {
            try {
                DuelArena.build(world, origin);
            } catch (RuntimeException e) {
                failure = "could not build duel arena: " + e.getMessage();
                return;
            }
        }

        String firstName = namePrefix + String.format(Locale.ROOT, "%02d", nextIndex) + "a";
        String secondName = namePrefix + String.format(Locale.ROOT, "%02d", nextIndex) + "b";
        firstBot = spawnAt(current.firstProfile(), current.firstKit(), current.side(),
                firstName, DuelBatch.sideSeed(current.seed(), current.side()));
        if (failure != null) {
            return;
        }
        secondBot = spawnAt(current.secondProfile(), current.secondKit(), 1 - current.side(),
                secondName, DuelBatch.sideSeed(current.seed(), 1 - current.side()));
        if (failure != null) {
            return;
        }

        firstEntity = firstBot.getEntity();
        secondEntity = secondBot.getEntity();
        if (firstEntity == null || secondEntity == null) {
            failure = "duel spawn returned a bot without an entity";
            return;
        }
        firstHits = 0;
        secondHits = 0;
        relativeTick = 1;
    }

    private PrimeBotPlayerEntity spawnAt(String profileId, String kitId, int side,
                                         String name, long combatSeed) {
        TuningRegistry registry = TuningRegistry.active();
        BotProfile profile = registry.profile(profileId).orElse(null);
        KitDefinition kit = registry.kit(kitId).orElse(null);
        if (profile == null || kit == null) {
            failure = "duel references missing "
                    + (profile == null ? "profile '" + profileId + "'"
                                       : "kit '" + kitId + "'");
            return null;
        }

        double x = origin.x + (side == 0 ? -SIDE_OFFSET : SIDE_OFFSET);
        Vec3d pos = new Vec3d(x, origin.y + 1.0, origin.z);
        PrimeBotManager.SpawnOutcome outcome =
                manager.spawn(name, world, pos, profile, kit, combatSeed);
        if (!outcome.ok()) {
            failure = "could not spawn '" + name + "': " + outcome.detail();
            return null;
        }

        ServerPlayerEntity entity = outcome.bot().getEntity();
        if (entity != null) {
            entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH)
                    .setBaseValue(START_HEALTH);
            entity.setHealth(START_HEALTH);
            entity.getHungerManager().setFoodLevel(20);
            entity.getHungerManager().setSaturationLevel(20.0f);
        }
        return outcome.bot();
    }

    // ── Finish ──────────────────────────────────────────────────────────

    /**
     * Removes drops left by the previous duel. A dead bot scatters its kit,
     * and {@code GoalContextFactory} counts any dropped item within 12 blocks
     * as loot, which makes the next fight chase gear instead of the opponent.
     */
    private void clearDroppedLoot() {
        Box box = new Box(
                origin.x - LOOT_CLEAR_RADIUS, origin.y - 3.0, origin.z - LOOT_CLEAR_RADIUS,
                origin.x + LOOT_CLEAR_RADIUS, origin.y + 8.0, origin.z + LOOT_CLEAR_RADIUS);
        for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, box, item -> true)) {
            item.discard();
        }
    }

    private void finishCurrent() {
        float first = firstHealth();
        float second = secondHealth();
        boolean timedOut = first > 0.0f && second > 0.0f;
        DuelRules.Winner winner = DuelRules.resolve(first, second);
        DuelResult result = new DuelResult(current.id(), current.seed(), current.side(),
                current.firstProfile(), current.secondProfile(),
                current.firstKit(), current.secondKit(),
                winner, timedOut, relativeTick, first, second, firstHits, secondHits);
        results.add(result);
        append(result);

        LOGGER.info("[PrimeBot] duel '{}' {} winner={} timedOut={} ticks={} health={}/{} hits={}/{}",
                result.planId(), current.firstProfile() + " vs " + current.secondProfile(),
                winner, timedOut, relativeTick, first, second, firstHits, secondHits);

        cleanup();
        current = null;
        if (nextIndex >= plans.size()) {
            finishBatch();
        }
    }

    private void finishBatch() {
        done = true;
        cleanup();
        current = null;
        if (onComplete != null) {
            onComplete.run();
        }
    }

    private void cleanup() {
        if (firstBot != null) {
            manager.remove(firstBot.getId());
        }
        if (secondBot != null) {
            manager.remove(secondBot.getId());
        }
        firstBot = null;
        secondBot = null;
        firstEntity = null;
        secondEntity = null;
    }

    private float firstHealth() {
        return health(firstEntity);
    }

    private float secondHealth() {
        return health(secondEntity);
    }

    private static float health(ServerPlayerEntity entity) {
        if (entity == null || entity.isRemoved()) {
            return 0.0f;
        }
        return entity.getHealth();
    }

    private void append(DuelResult result) {
        String line = String.format(Locale.ROOT,
                "{\"plan\":\"%s\",\"seed\":%d,\"side\":%d,\"first\":\"%s\",\"second\":\"%s\","
                        + "\"firstKit\":\"%s\",\"secondKit\":\"%s\",\"winner\":\"%s\","
                        + "\"timedOut\":%s,\"ticks\":%d,\"firstHealth\":%.3f,"
                        + "\"secondHealth\":%.3f,\"firstHits\":%d,\"secondHits\":%d}%n",
                result.planId(), result.seed(), result.side(),
                result.firstProfile(), result.secondProfile(),
                result.firstKit(), result.secondKit(), result.winner(),
                result.timedOut(), result.ticks(), result.firstHealth(),
                result.secondHealth(), result.firstHits(), result.secondHits());
        try {
            Path parent = outputPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(outputPath, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.warn("[PrimeBot] could not append duel result {}: {}",
                    outputPath, e.getMessage());
        }
    }
}
