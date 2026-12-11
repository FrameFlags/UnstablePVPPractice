package com.frameflags.unstablepvppractice;

import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Remembers the last match selections (kit, bot count, difficulty) across
 * game restarts. The three pending fields are the single source of truth for
 * the setup screen, so loading writes them back where everything already
 * reads them.
 */
public final class ClientPrefs {

    private static final Path FILE = FabricLoader.getInstance().getConfigDir()
            .resolve("unstablepvppractice-client.properties");

    private ClientPrefs() {
    }

    public static void load() {
        Properties properties = new Properties();
        if (Files.exists(FILE)) {
            try (InputStream in = Files.newInputStream(FILE)) {
                properties.load(in);
            } catch (Exception ignored) {
                return;
            }
        }
        String kit = properties.getProperty("kit", "");
        if (!kit.isEmpty()) {
            UnstablePVPPracticeClient.pendingKitId = kit;
        }
        String difficulty = properties.getProperty("difficulty", "");
        if (!difficulty.isEmpty()) {
            UnstablePVPPracticeClient.pendingDifficulty = difficulty;
        }
        try {
            UnstablePVPPracticeClient.pendingBots =
                    Integer.parseInt(properties.getProperty("bots", "3"));
        } catch (NumberFormatException ignored) {
            // Keep the default count.
        }
    }

    public static void save(String kitId, int bots, String difficulty) {
        Properties properties = new Properties();
        properties.setProperty("kit", kitId == null ? "" : kitId);
        properties.setProperty("bots", Integer.toString(bots));
        properties.setProperty("difficulty", difficulty == null ? "" : difficulty);
        try (OutputStream out = Files.newOutputStream(FILE)) {
            properties.store(out, "Unstable PVP Practice - last match selections");
        } catch (Exception ignored) {
            // A lost preference must never break a match start.
        }
    }
}
