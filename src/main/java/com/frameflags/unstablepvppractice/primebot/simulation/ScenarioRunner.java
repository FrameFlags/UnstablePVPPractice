package com.frameflags.unstablepvppractice.primebot.simulation;

import com.frameflags.unstablepvppractice.primebot.PrimeBot;
import com.frameflags.unstablepvppractice.primebot.bot.BotTeamJoiner;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Runs scenarios one after another through the real engine and records a trace.
 *
 * <p>The runner is driven by {@link ScenarioService}'s two permanent listeners;
 * it never registers one of its own. A scenario always runs its full window:
 * stopping on the last expected hit would make final goals depend on the
 * expectation and would hide a late swing.
 *
 * <p>Relative tick 1 is the first server tick after the bots spawn. Damage seen
 * during that tick and the end-of-tick snapshot therefore share a number.
 */
public final class ScenarioRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private final MinecraftServer server;
    private final PrimeBotManager manager;
    private final ServerWorld world;
    private final Vec3d origin;
    private final List<ScenarioDefinition> definitions;
    private final Path traceDir;
    private final boolean calibrate;

    private final List<ScenarioResult> results = new ArrayList<>();
    private final Map<ServerPlayerEntity, String> namesByEntity = new LinkedHashMap<>();
    private final List<PrimeBotPlayerEntity> spawned = new ArrayList<>();
    private final Set<String> createdTeams = new HashSet<>();

    private List<TraceLine> lines = new ArrayList<>();
    private List<TraceHit> hits = new ArrayList<>();
    private ScenarioDefinition current;
    private int nextIndex;
    private int relativeTick;
    private long startServerTick;
    private boolean done;
    private Runnable onComplete;

    public ScenarioRunner(MinecraftServer server,
                          PrimeBotManager manager,
                          ServerWorld world,
                          Vec3d origin,
                          List<ScenarioDefinition> definitions,
                          Path traceDir,
                          boolean calibrate) {
        this.server = server;
        this.manager = manager;
        this.world = world;
        this.origin = origin;
        this.definitions = List.copyOf(definitions);
        this.traceDir = traceDir;
        this.calibrate = calibrate;
        if (definitions.isEmpty()) {
            done = true;
        }
    }

    /** Called by the service after a run finishes; used by the command to report. */
    public void onComplete(Runnable callback) {
        this.onComplete = callback;
    }

    public boolean belongsTo(MinecraftServer candidate) {
        return candidate == server;
    }

    public boolean isDone() {
        return done;
    }

    public boolean isBusy() {
        return !done;
    }

    public List<ScenarioResult> results() {
        return List.copyOf(results);
    }

    public String currentScenarioId() {
        return current == null ? null : current.id();
    }

    // ── Tick and damage hooks ───────────────────────────────────────────

    public void onEndTick() {
        if (done) {
            return;
        }
        if (current == null) {
            // Perception tiers are keyed to the absolute server tick, so the
            // same launch offset can shift the whole fight by one tick.
            if (Math.floorMod(server.getTicks(), ScenarioService.START_PHASE_TICKS) != 0) {
                return;
            }
            spawnNext();
            return;
        }
        lines.add(new TraceTick(relativeTick, snapshotStates()));
        if (relativeTick >= current.maxTicks()) {
            finishCurrent();
        } else {
            relativeTick++;
        }
    }

    public void onDamage(LivingEntity entity, DamageSource source,
                         float baseTaken, float taken, boolean blocked) {
        if (current == null || relativeTick < 1) {
            return;
        }
        String victim = namesByEntity.get(entity);
        if (victim == null) {
            return;
        }
        Entity attacker = source.getAttacker();
        String attackerName = attacker == null ? null : namesByEntity.get(attacker);
        if (attackerName == null) {
            return;
        }
        TraceHit hit = new TraceHit(relativeTick, attackerName, victim, taken);
        hits.add(hit);
        // Hits go into the trace as they happen, before that tick's snapshot line,
        // so a replay can step onto the exact tick a swing landed.
        lines.add(hit);
    }

    // ── Spawn ───────────────────────────────────────────────────────────

    private void spawnNext() {
        current = definitions.get(nextIndex++);
        lines = new ArrayList<>();
        hits = new ArrayList<>();
        namesByEntity.clear();
        spawned.clear();
        createdTeams.clear();
        relativeTick = 1;
        startServerTick = server.getTicks();
        // Scenarios share one GameTest structure and several kits place water,
        // lava and cobwebs. Rebuild the duel arena before every scenario or the
        // next fight inherits the last one's fluid: the same launch then records
        // two different fights, which is exactly what the trace check forbids.
        DuelArena.build(world, origin.add(4.0, 1.0, 4.0));
        lines.add(new TraceHeader(TraceCodec.VERSION, current.id(), startServerTick,
                current.bots().stream()
                        .map(bot -> new TraceBot(bot.name(), bot.profileId(), bot.kitId(),
                                bot.team(), bot.health()))
                        .toList()));

        TuningRegistry registry = TuningRegistry.active();
        for (ScenarioBot spec : current.bots()) {
            BotProfile profile = registry.profile(spec.profileId()).orElse(null);
            KitDefinition kit = registry.kit(spec.kitId()).orElse(null);
            if (profile == null || kit == null) {
                abort("references missing "
                        + (profile == null ? "profile '" + spec.profileId() + "'"
                                           : "kit '" + spec.kitId() + "'"));
                return;
            }

            Vec3d pos = new Vec3d(origin.x + spec.offsetX(), origin.y + 1.0,
                    origin.z + spec.offsetZ());
            PrimeBotManager.SpawnOutcome outcome =
                    manager.spawn(spec.name(), world, pos, profile, kit);
            if (!outcome.ok()) {
                abort("could not spawn '" + spec.name() + "': " + outcome.detail());
                return;
            }

            PrimeBotPlayerEntity bot = outcome.bot();
            ServerPlayerEntity entity = bot.getEntity();
            if (entity == null) {
                abort("spawned '" + spec.name() + "' without an entity");
                return;
            }
            entity.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(spec.health());
            entity.setHealth((float) spec.health());
            entity.getHungerManager().setFoodLevel(20);
            entity.getHungerManager().setSaturationLevel(20.0f);

            if (spec.team() != null) {
                Scoreboard scoreboard = server.getScoreboard();
                if (scoreboard.getTeam(spec.team()) == null) {
                    createdTeams.add(spec.team());
                }
                BotTeamJoiner.apply(entity, spec.team());
            }

            namesByEntity.put(entity, spec.name());
            spawned.add(bot);
        }

        LOGGER.info("[PrimeBot] scenario '{}' started: {} bots, {} ticks, origin {}",
                current.id(), current.bots().size(), current.maxTicks(), origin);
    }

    // ── Finish ──────────────────────────────────────────────────────────

    private void finishCurrent() {
        // Sorted so a trace body is comparable across JVM launches.
        Map<String, String> finalGoals = new java.util.TreeMap<>();
        for (ScenarioBot spec : current.bots()) {
            finalGoals.put(spec.name(), finalGoal(spec.name()));
        }
        lines.add(new TraceEnd(relativeTick, finalGoals));

        Path tracePath = traceDir.resolve(current.id() + ".jsonl");
        String traceError = writeTrace(tracePath);
        ScenarioResult measured =
                new ScenarioResult(current.id(), hits, finalGoals, tracePath, List.of());
        List<String> mismatches = new ArrayList<>();
        if (traceError != null) {
            mismatches.add(traceError);
        }
        if (calibrate) {
            LOGGER.info("[PrimeBot] scenario '{}' calibrate: hits={} finalGoals={}",
                    current.id(), hits, finalGoals);
        } else {
            mismatches.addAll(ExpectationVerifier.compare(
                    current.expectation(), measured, goalsNearEnd()));
        }
        results.add(new ScenarioResult(current.id(), hits, finalGoals, tracePath, mismatches));
        LOGGER.info("[PrimeBot] scenario '{}' {} hits={} finalGoals={} trace={}",
                current.id(), status(mismatches), hits.size(), finalGoals, tracePath);

        cleanup();
        current = null;
        if (nextIndex >= definitions.size()) {
            done = true;
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    private void abort(String reason) {
        String id = current.id();
        lines.add(new TraceEnd(0, Map.of()));
        Path tracePath = traceDir.resolve(id + ".jsonl");
        String traceError = writeTrace(tracePath);
        List<String> mismatches = new ArrayList<>();
        mismatches.add(id + ": " + reason);
        if (traceError != null) {
            mismatches.add(traceError);
        }
        results.add(new ScenarioResult(id, hits, Map.of(), tracePath, mismatches));
        LOGGER.warn("[PrimeBot] scenario '{}' aborted: {}", id, reason);
        cleanup();
        current = null;
        if (nextIndex >= definitions.size()) {
            done = true;
            if (onComplete != null) {
                onComplete.run();
            }
        }
    }

    private String status(List<String> mismatches) {
        if (calibrate) {
            return "calibrate";
        }
        return mismatches.isEmpty() ? "passed" : "FAILED";
    }

    private String writeTrace(Path path) {
        try {
            TraceWriter.write(path, lines);
            return null;
        } catch (IOException e) {
            LOGGER.warn("[PrimeBot] could not write trace {}: {}", path, e.getMessage());
            return current.id() + ": could not write trace: " + e.getMessage();
        }
    }

    private String finalGoal(String name) {
        Optional<PrimeBotPlayerEntity> bot = manager.byName(name);
        if (bot.isEmpty() || bot.get().getDecision() == null) {
            return GoalType.IDLE.name();
        }
        return bot.get().getDecision().winner().name();
    }

    /**
     * Goals each bot picked near the end of the window. The final tick alone is
     * a coin flip between neighbouring plans, so the verifier accepts a goal
     * the bot settled on a few ticks earlier.
     */
    private Map<String, Set<String>> goalsNearEnd() {
        int from = Math.max(1, relativeTick - ExpectationVerifier.GOAL_TAIL_TICKS + 1);
        Map<String, Set<String>> goals = new LinkedHashMap<>();
        for (TraceLine line : lines) {
            if (line instanceof TraceTick tick && tick.tick() >= from) {
                for (TraceBotState state : tick.bots()) {
                    goals.computeIfAbsent(state.name(), key -> new HashSet<>()).add(state.goal());
                }
            }
        }
        return goals;
    }

    private List<TraceBotState> snapshotStates() {
        List<TraceBotState> states = new ArrayList<>(current.bots().size());
        for (ScenarioBot spec : current.bots()) {
            Optional<PrimeBotPlayerEntity> bot = manager.byName(spec.name());
            ServerPlayerEntity entity = bot.map(PrimeBotPlayerEntity::getEntity).orElse(null);
            String goal = bot.map(PrimeBotPlayerEntity::getDecision)
                    .map(decision -> decision.winner().name())
                    .orElse(GoalType.IDLE.name());
            if (entity == null || entity.isRemoved()) {
                states.add(new TraceBotState(spec.name(), goal, 0.0, 0.0, 0.0, 0.0));
            } else {
                // Relative to the run origin: two runs of one scenario in different
                // GameTest structures must produce the same trace.
                states.add(new TraceBotState(spec.name(), goal, entity.getHealth(),
                        entity.getX() - origin.x,
                        entity.getY() - origin.y,
                        entity.getZ() - origin.z));
            }
        }
        return states;
    }

    private void cleanup() {
        for (PrimeBotPlayerEntity bot : spawned) {
            manager.remove(bot.getId());
        }
        spawned.clear();
        namesByEntity.clear();
        Scoreboard scoreboard = server.getScoreboard();
        for (String team : createdTeams) {
            var existing = scoreboard.getTeam(team);
            if (existing != null) {
                scoreboard.removeTeam(existing);
            }
        }
        createdTeams.clear();
    }
}
