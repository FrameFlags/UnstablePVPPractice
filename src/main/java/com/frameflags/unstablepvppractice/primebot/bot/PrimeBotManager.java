package com.frameflags.unstablepvppractice.primebot.bot;

import com.frameflags.unstablepvppractice.primebot.tuning.BotDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;

import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Vec3d;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Manages the lifecycle of all PrimeBot instances on a server.
 *
 * <p>Thread-safe for reads; mutations must happen on the server thread.
 * Multiple bots can coexist simultaneously.
 */
public final class PrimeBotManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private final MinecraftServer server;
    private final Map<UUID, PrimeBotPlayerEntity> botsById = new LinkedHashMap<>();
    private final Map<String, UUID> nameIndex = new LinkedHashMap<>();
    private record PendingDeath(long notBefore, boolean respawn) {}

    private final Map<UUID, PendingDeath> pendingDeaths = new LinkedHashMap<>();
    private final TickBudget tickBudget = new TickBudget();
    // ML fights need the dead side to stay dead. The decision is captured
    // at death because toggling mid-batch must not flip pending deaths.
    private volatile boolean respawnBots = true;

    // Bots owned by a suspended practice match. Every AI pass skips them;
    // resuming removes the id and the normal pipeline picks them up again.
    private final Set<UUID> pausedBots = new LinkedHashSet<>();

    /**
     * Delay between death and respawn. Long enough for the death callback and
     * the inventory drop to finish, short enough that a bot in a match is not
     * gone for a noticeable stretch.
     */
    private static final int RESPAWN_DELAY_TICKS = 20;

    public PrimeBotManager(MinecraftServer server) {
        this.server = Objects.requireNonNull(server);
    }

    /**
     * Controls whether bots respawn after death. When disabled, a dead bot
     * is removed from the server on the next scheduled death tick instead.
     */
    public void setRespawnBots(boolean enabled) {
        this.respawnBots = enabled;
    }

    /** Current respawn policy; practice matches snapshot and restore it. */
    public boolean respawnsEnabled() {
        return respawnBots;
    }

    // ── Pause controls ──────────────────────────────────────────────────

    /** Suspends or resumes one bot's AI passes without touching its entity. */
    public void setPaused(UUID id, boolean paused) {
        if (id == null) return;
        if (paused) {
            pausedBots.add(id);
        } else {
            pausedBots.remove(id);
        }
    }

    public boolean isPaused(UUID id) {
        return id != null && pausedBots.contains(id);
    }

    public void pauseAll(Collection<UUID> ids) {
        if (ids != null) pausedBots.addAll(ids);
    }

    public void resumeAll(Collection<UUID> ids) {
        if (ids != null) pausedBots.removeAll(ids);
    }

    // ── Spawn result ────────────────────────────────────────────────────

    public enum SpawnResult {
        OK, NAME_TAKEN, INVALID_NAME, WORLD_UNAVAILABLE, ERROR
    }

    public record SpawnOutcome(SpawnResult result, PrimeBotPlayerEntity bot, String detail) {
        public boolean ok() { return result == SpawnResult.OK; }
    }

    // ── Spawn ───────────────────────────────────────────────────────────

    /**
     * Creates and registers a new PrimeBot.
     *
     * @param name  player name (1-16 chars, A-Z a-z 0-9 _)
     * @param world world to spawn in
     * @param pos   spawn position
     * @return outcome with the bot on success
     */
    public SpawnOutcome spawn(String name, ServerWorld world, Vec3d pos) {
        TuningRegistry registry = TuningRegistry.active();
        BotProfile profile = registry.profile("default").orElseThrow(() ->
                new IllegalStateException("missing built-in profile 'default'"));
        KitDefinition kit = registry.kit("none").orElseThrow(() ->
                new IllegalStateException("missing built-in kit 'none'"));
        return spawn(name, world, pos, profile, kit);
    }

    /**
     * Creates and registers a new PrimeBot with an explicit profile and kit.
     * Command and API paths use this overload; the three-argument overload is
     * the legacy deterministic default.
     */
    public SpawnOutcome spawn(String name, ServerWorld world, Vec3d pos,
                              BotProfile profile, KitDefinition kit) {
        return spawn(name, world, pos, profile, kit,
                PrimeBotPlayerEntity.seedFor(Uuids.getOfflinePlayerUuid(name)));
    }

    /**
     * Spawns with an explicit combat seed. Duel batches use this to replay a
     * plan under a different bot name; every other path keeps the name-derived
     * seed.
     */
    public SpawnOutcome spawn(String name, ServerWorld world, Vec3d pos,
                              BotProfile profile, KitDefinition kit,
                              long combatSeed) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(kit, "kit");
        if (!isValidPlayerName(name)) {
            return new SpawnOutcome(SpawnResult.INVALID_NAME, null,
                    "Name must be 1-16 chars of A-Z a-z 0-9 _");
        }

        String key = name.toLowerCase(Locale.ROOT);
        if (nameIndex.containsKey(key)) {
            return new SpawnOutcome(SpawnResult.NAME_TAKEN, null,
                    "A bot named '" + name + "' already exists");
        }
        if (server.getPlayerManager().getPlayer(name) != null) {
            return new SpawnOutcome(SpawnResult.NAME_TAKEN, null,
                    "A real player named '" + name + "' is online");
        }
        if (world == null) {
            return new SpawnOutcome(SpawnResult.WORLD_UNAVAILABLE, null,
                    "World is null");
        }

        try {
            PrimeBotPlayerEntity bot = PrimeBotPlayerEntity.create(
                    server, world, name, pos, profile, kit, combatSeed);
            botsById.put(bot.getId(), bot);
            nameIndex.put(key, bot.getId());
            return new SpawnOutcome(SpawnResult.OK, bot, null);
        } catch (Exception e) {
            LOGGER.error("[PrimeBot] Failed to spawn '{}'", name, e);
            return new SpawnOutcome(SpawnResult.ERROR, null,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /**
     * Spawns from a datapack template. The loader has already checked that the
     * refs resolve, but the registry can change between a reload and a spawn,
     * so a missing ref is reported instead of thrown.
     */
    public SpawnOutcome spawn(String name, ServerWorld world, Vec3d pos,
                              BotDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        TuningRegistry registry = TuningRegistry.active();

        BotProfile profile = registry.profile(definition.profileId()).orElse(null);
        KitDefinition kit = registry.kit(definition.kitId()).orElse(null);
        if (profile == null || kit == null) {
            String missing = profile == null
                    ? "profile '" + definition.profileId() + "'"
                    : "kit '" + definition.kitId() + "'";
            return new SpawnOutcome(SpawnResult.ERROR, null,
                    "Bot definition '" + definition.id() + "' references missing " + missing);
        }

        SpawnOutcome outcome = spawn(name, world, pos, profile, kit);
        if (outcome.ok()) {
            BotTeamJoiner.apply(outcome.bot().getEntity(), definition.team());
        }
        return outcome;
    }

    // ── Remove ──────────────────────────────────────────────────────────

    public boolean remove(String name) {
        UUID id = nameIndex.get(name.toLowerCase(Locale.ROOT));
        return id != null && remove(id);
    }

    public boolean remove(UUID id) {
        pendingDeaths.remove(id);
        PrimeBotPlayerEntity bot = botsById.remove(id);
        if (bot == null) return false;

        nameIndex.remove(bot.getName().toLowerCase(Locale.ROOT));

        // Clear targeting from other bots that targeted this one
        // (Phase 1 has no targeting, but the slot is here for Phase 2+)

        bot.disconnect(server);
        LOGGER.info("[PrimeBot] Removed '{}'", bot.getName());
        return true;
    }

    public int removeAll() {
        List<UUID> ids = new ArrayList<>(botsById.keySet());
        int removed = 0;
        for (UUID id : ids) {
            if (remove(id)) removed++;
        }
        return removed;
    }

    // ── Death & Respawn ─────────────────────────────────────────────────

    /**
     * Handles a bot's death. The bot stays registered; {@link #tickRespawns}
     * then respawns it or removes it, based on the {@code respawn_bot} setting
     * at the death. Removing here would make death a one-way door.
     */
    public void handleBotDeath(PrimeBotPlayerEntity bot) {
        if (bot == null) return;
        bot.handleDeath();
        if (bot.getLifecycle() == BotLifecycle.DEAD) {
            pendingDeaths.putIfAbsent(bot.getId(),
                    new PendingDeath((long) server.getTicks() + RESPAWN_DELAY_TICKS, respawnBots));
        }
    }

    /**
     * Respawns a dead bot. The underlying entity is replaced.
     */
    public PrimeBotPlayerEntity respawn(PrimeBotPlayerEntity bot) {
        if (bot == null) return null;
        return bot.respawn(server);
    }

    /**
     * Runs the scheduled respawns before the pass pipeline so a bot that comes
     * back this tick is already visible to perception and decision.
     */
    private void tickRespawns(long serverTick) {
        if (pendingDeaths.isEmpty()) return;

        // Untracking requires no iteration-order guarantees because remove()
        // operates on botsById and nameIndex after this entry is detached.
        Iterator<Map.Entry<UUID, PendingDeath>> it = pendingDeaths.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PendingDeath> entry = it.next();
            PendingDeath pending = entry.getValue();
            if (isPaused(entry.getKey())) continue;
            if (pending.notBefore() > serverTick) continue;

            PrimeBotPlayerEntity bot = botsById.get(entry.getKey());
            if (bot == null) {
                it.remove();
                continue;
            }
            if (!pending.respawn()) {
                // Detach before calling remove(): it clears this same map.
                it.remove();
                remove(entry.getKey());
                continue;
            }
            if (bot.getLifecycle() == BotLifecycle.DEAD) {
                respawn(bot);
            }
            if (bot.getLifecycle() == BotLifecycle.ACTIVE) {
                it.remove();
            } else {
                // A failed respawn should not be retried every tick.
                entry.setValue(new PendingDeath(serverTick + RESPAWN_DELAY_TICKS, true));
            }
        }
    }

    // ── Queries ─────────────────────────────────────────────────────────

    public boolean isBot(ServerPlayerEntity entity) {
        if (entity == null) return false;
        for (PrimeBotPlayerEntity bot : botsById.values()) {
            if (bot.getEntity() == entity) return true;
        }
        return false;
    }

    public boolean isBot(UUID id) {
        return botsById.containsKey(id);
    }

    public Optional<PrimeBotPlayerEntity> byName(String name) {
        UUID id = nameIndex.get(name.toLowerCase(Locale.ROOT));
        return id == null ? Optional.empty() : Optional.ofNullable(botsById.get(id));
    }

    public Optional<PrimeBotPlayerEntity> byId(UUID id) {
        return Optional.ofNullable(botsById.get(id));
    }

    public Collection<PrimeBotPlayerEntity> all() {
        return Collections.unmodifiableCollection(botsById.values());
    }

    public List<String> names() {
        List<String> out = new ArrayList<>(botsById.size());
        for (PrimeBotPlayerEntity b : botsById.values()) out.add(b.getName());
        return out;
    }

    public int count() {
        return botsById.size();
    }

    public MinecraftServer getServer() {
        return server;
    }

    // ── Tick (Actuation & Cleanup) ──────────────────────────────────────

    /**
     * Runs every pass of {@code START_SERVER_TICK} in order and records each
     * duration into {@link #getTickBudget()}.
     *
     * <p>This is the single caller the passes share, so the order lives in one
     * place: perception feeds decision, decision feeds defense and combat,
     * combat queues actuation, and actuation must be last so its inputs land
     * before the world tick. The individual pass methods stay public for
     * focused tests.
     */
    public void tickAll(long serverTick) {
        tickRespawns(serverTick);

        long start = System.nanoTime();
        tickPerceptionAll(serverTick);
        tickBudget.record(TickBudget.Stage.PERCEPTION, System.nanoTime() - start);

        start = System.nanoTime();
        tickDecisionAll(serverTick);
        tickBudget.record(TickBudget.Stage.DECISION, System.nanoTime() - start);

        start = System.nanoTime();
        tickDefenseAll(serverTick);
        tickBudget.record(TickBudget.Stage.DEFENSE, System.nanoTime() - start);

        start = System.nanoTime();
        tickCombatAll(serverTick);
        tickBudget.record(TickBudget.Stage.COMBAT, System.nanoTime() - start);

        start = System.nanoTime();
        tickNavigationAll(serverTick);
        tickBudget.record(TickBudget.Stage.NAVIGATION, System.nanoTime() - start);

        start = System.nanoTime();
        tickActuationAll();
        tickBudget.record(TickBudget.Stage.ACTUATION, System.nanoTime() - start);

        tickBudget.tick();
    }

    /** Per-pass timing for the bot tick; see {@link TickBudget}. */
    public TickBudget getTickBudget() {
        return tickBudget;
    }

    /**
     * Executes the perception pass for all active bots.
     * Runs in START_SERVER_TICK prior to decision systems and actuation.
     */
    public void tickPerceptionAll(long serverTick) {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            try {
                bot.tickPerception(serverTick);
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error during perception pass for '{}'", bot.getName(), e);
            }
        }
    }

    /**
     * Executes the decision pass for all active bots: perception data in,
     * scored goal winner plus action plan out. Runs between the perception
     * and actuation passes.
     */
    public void tickDecisionAll(long serverTick) {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            try {
                bot.tickDecision(serverTick);
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error during decision pass for '{}'", bot.getName(), e);
            }
        }
    }

    /**
     * Executes the defensive pass for all active bots: decision intents in,
     * shield/axe/bucket/consumable actions out. Runs between the decision and
     * melee passes so the melee tick sees the guard state it must respect.
     */
    public void tickDefenseAll(long serverTick) {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            try {
                bot.tickDefense(serverTick);
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error during defense pass for '{}'", bot.getName(), e);
            }
        }
    }

    /**
     * Executes the melee combat pass for all active bots: decision snapshot +
     * perception in, movement/rotation inputs and attack actions out. Runs
     * between the decision and actuation passes.
     */
    public void tickCombatAll(long serverTick) {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            try {
                bot.tickCombat(serverTick);
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error during combat pass for '{}'", bot.getName(), e);
            }
        }
    }

    /**
     * Executes the navigation pass for all active bots: local 3D A* planning
     * plus waypoint following. Runs after combat so a route can override a
     * straight-line approach, and before actuation so its inputs land last.
     */
    public void tickNavigationAll(long serverTick) {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            try {
                bot.tickNavigation(serverTick);
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error during navigation pass for '{}'", bot.getName(), e);
            }
        }
    }

    /**
     * Executes the actuation pass for all active bots at the start of the server tick.
     * This ensures movement inputs, smooth rotation, and one-shot actions are applied
     * before Minecraft's world tick runs player physics.
     *
     * <p>Bots that queued a guard lower go first. The defense pass runs before
     * the melee pass, so a defender can decide to drop its shield in the same
     * tick an attacker queues a swing; draining the attacker first would land
     * that swing on the stale block. This is the only ordering the pipeline
     * needs, and it leaves the normal insertion order untouched.
     */
    public void tickActuationAll() {
        if (botsById.isEmpty()) return;
        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        List<PrimeBotPlayerEntity> guardLowers = new ArrayList<>();
        List<PrimeBotPlayerEntity> rest = new ArrayList<>();
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            if (bot.getActuator().hasPendingClearActiveItem()) {
                guardLowers.add(bot);
            } else {
                rest.add(bot);
            }
        }
        for (PrimeBotPlayerEntity bot : guardLowers) actuate(bot);
        for (PrimeBotPlayerEntity bot : rest) actuate(bot);
    }

    private void actuate(PrimeBotPlayerEntity bot) {
        try {
            bot.tickActuation();
        } catch (Exception e) {
            LOGGER.error("[PrimeBot] Error during actuation pass for '{}'", bot.getName(), e);
        }
    }

    /**
     * Called at the end of each server tick for stale entity cleanup.
     */
    public void tick() {
        if (botsById.isEmpty()) return;

        List<PrimeBotPlayerEntity> snapshot = new ArrayList<>(botsById.values());
        for (PrimeBotPlayerEntity bot : snapshot) {
            if (isPaused(bot.getId())) continue;
            ServerPlayerEntity entity = bot.getEntity();
            if (entity == null || entity.isRemoved()) {
                // A dead bot is between lives: the respawn schedule owns it,
                // and removing it here would cancel the respawn.
                BotLifecycle state = bot.getLifecycle();
                if (state == BotLifecycle.DEAD || state == BotLifecycle.RESPAWNING) {
                    continue;
                }
                LOGGER.warn("[PrimeBot] '{}' entity was removed externally; cleaning up", bot.getName());
                remove(bot.getId());
            }
        }
    }

    // ── Validation ──────────────────────────────────────────────────────

    public static boolean isValidPlayerName(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }
}
