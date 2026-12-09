package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.recording.Recording;
import com.frameflags.unstablepvppractice.primebot.recording.RecordingReader;
import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Records every practice fight with the bundled dataset recorder (both sides:
 * position, health, hunger, armor, inventory, effects, actions and damage
 * events every tick), then analyzes the finished file off the server thread and
 * folds the lessons into {@link PracticeLearning}.
 */
public final class FightRecorder {
    /** One worker so two match-end analyses never compete. */
    private static final ExecutorService ANALYSIS = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "uvpp-fight-analysis");
        thread.setDaemon(true);
        return thread;
    });

    private static boolean recording;

    private FightRecorder() {
    }

    public static synchronized void start(MinecraftServer server, String label) {
        if (recording || server == null) {
            return;
        }
        try {
            RecordingService.start(server, label, true);
            recording = true;
            UnstablePVPPractice.LOGGER.info("[UVPP] Recording fight: {}", label);
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Could not start fight recording: {}", e.toString());
        }
    }

    /** Finalizes the recording and queues analysis on the worker thread. */
    public static synchronized void stopAndAnalyze(MinecraftServer server, String playerName,
                                                   String reason) {
        if (!recording || server == null) {
            return;
        }
        recording = false;
        Path path = null;
        try {
            RecordingService.Summary summary = RecordingService.stop(server, reason);
            if (summary != null) {
                path = summary.path();
            }
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Could not stop fight recording: {}", e.toString());
            return;
        }
        if (path == null || playerName == null || playerName.isEmpty()) {
            return;
        }
        final Path file = path;
        ANALYSIS.submit(() -> analyze(file, playerName));
    }

    /** Finalizes without analysis (shutdown, disconnect). */
    public static synchronized void stop(MinecraftServer server, String reason) {
        if (!recording || server == null) {
            return;
        }
        recording = false;
        try {
            RecordingService.stop(server, reason);
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Could not stop fight recording: {}", e.toString());
        }
    }

    private static void analyze(Path file, String playerName) {
        try {
            Recording recording = RecordingReader.read(file);
            Map<String, List<FightFrame>> frames = FightFrames.from(recording);
            FightAnalyzer.Result result = FightAnalyzer.analyze(frames, playerName);
            if (PracticeLearning.apply(result)) {
                AdaptiveTuningStore.save();
            }
            Path report = file.resolveSibling(file.getFileName() + ".analysis.md");
            Files.writeString(report, result.report());
            UnstablePVPPractice.LOGGER.info("[UVPP] Fight analyzed: {}", report);
        } catch (Exception e) {
            UnstablePVPPractice.LOGGER.warn("[UVPP] Fight analysis failed: {}", e.toString());
        }
    }
}
