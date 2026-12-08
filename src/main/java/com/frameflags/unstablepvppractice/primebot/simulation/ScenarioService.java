package com.frameflags.unstablepvppractice.primebot.simulation;

import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Owns the one permanent tick and damage listener pair for simulation runs.
 *
 * <p>Registering per run would leak a listener per scenario; a shared service
 * with nullable runners cannot. Both hooks are no-ops while idle. Scenarios and
 * duel batches share the pair and are mutually exclusive: both spawn real bots
 * and read the same damage stream, so running them together would mix the
 * evidence.
 *
 * <p>Traces and duel records live under {@code logs/primebot-traces/}, which is
 * already gitignored: they are evidence, not source.
 */
public final class ScenarioService {

    private static final String TRACE_DIRECTORY = "logs/primebot-traces";

    /**
     * Common period of the timers a fight depends on: perception tiers run
     * every 1, 2 and 5 ticks, the tracker goes stale after 40, and decision
     * jitter holds for 8. Starting on a multiple of their LCM keeps a later
     * launch from replaying the same fight one perception tick out of phase.
     */
    static final int START_PHASE_TICKS = 40;

    private static ScenarioRunner active;
    private static DuelRunner activeDuel;
    private static boolean installed;

    private ScenarioService() {}

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            ScenarioRunner runner = active;
            if (runner != null && runner.belongsTo(server)) {
                runner.onEndTick();
            }
            DuelRunner duel = activeDuel;
            if (duel != null && duel.belongsTo(server)) {
                duel.onEndTick();
            }
        });
    }

    public static synchronized ScenarioRunner start(MinecraftServer server,
                                                    PrimeBotManager manager,
                                                    ServerWorld world,
                                                    Vec3d origin,
                                                    List<ScenarioDefinition> definitions,
                                                    boolean calibrate) {
        if (isBusy()) {
            throw new IllegalStateException(
                    "a simulation run is already active: " + activeId());
        }
        active = new ScenarioRunner(server, manager, world, origin, definitions,
                traceDirectory(), calibrate);
        return active;
    }

    /**
     * Starts a duel batch. The runner appends one line per duel to
     * {@code logs/primebot-traces/duels.jsonl}.
     */
    public static synchronized DuelRunner startDuel(MinecraftServer server,
                                                    PrimeBotManager manager,
                                                    ServerWorld world,
                                                    Vec3d origin,
                                                    List<DuelBatch.DuelPlan> plans,
                                                    int maxTicks,
                                                    String namePrefix,
                                                    boolean buildArena) {
        if (isBusy()) {
            throw new IllegalStateException(
                    "a simulation run is already active: " + activeId());
        }
        activeDuel = new DuelRunner(server, manager, world, origin, plans, maxTicks,
                namePrefix, buildArena, traceDirectory().resolve("duels.jsonl"));
        return activeDuel;
    }

    public static ScenarioRunner current() {
        return active;
    }

    public static DuelRunner currentDuel() {
        return activeDuel;
    }

    public static boolean isBusy() {
        ScenarioRunner runner = active;
        DuelRunner duel = activeDuel;
        return (runner != null && !runner.isDone())
                || (duel != null && !duel.isDone());
    }

    private static String activeId() {
        ScenarioRunner runner = active;
        if (runner != null && !runner.isDone()) {
            return "scenario '" + runner.currentScenarioId() + "'";
        }
        DuelRunner duel = activeDuel;
        if (duel != null && !duel.isDone()) {
            return "duel '" + duel.currentPlanId() + "'";
        }
        return "none";
    }

    public static Path traceDirectory() {
        return FabricLoader.getInstance().getGameDir().resolve(TRACE_DIRECTORY);
    }

    public static List<String> savedTraceIds() throws IOException {
        Path dir = traceDirectory();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".jsonl"))
                    .map(name -> name.substring(0, name.length() - ".jsonl".length()))
                    .sorted()
                    .toList();
        }
    }

    public static boolean traceExists(String id) {
        return Files.isRegularFile(traceDirectory().resolve(id + ".jsonl"));
    }

    public static TraceReplay readTrace(String id)
            throws IOException, SimulationValidationException {
        return new TraceReplay(TraceReader.read(traceDirectory().resolve(id + ".jsonl")));
    }
}
