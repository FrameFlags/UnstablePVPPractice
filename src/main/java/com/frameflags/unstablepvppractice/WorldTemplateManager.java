package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Installs each arena's bundled real map into the saves folder and opens it.
 * One world per arena: the map itself is the level.
 */
@Environment(EnvType.CLIENT)
public final class WorldTemplateManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("unstablepvppractice");

    private WorldTemplateManager() {
    }

    /** Extracts the arena world once. Returns true when the save is ready. */
    public static boolean ensureArenaWorld(ContentData.ArenaDef arena) {
        if (arena == null || arena.world == null || arena.save_name == null) {
            return false;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        Path savesDir = client.getLevelStorage().getSavesDirectory();
        Path targetDir = savesDir.resolve(arena.save_name);

        if (Files.exists(targetDir.resolve("level.dat"))) {
            LOGGER.info("[UVPP] Arena world already installed at {}", targetDir);
            return true;
        }

        try {
            if (Files.exists(targetDir)) {
                deleteDirectory(targetDir);
            }
        } catch (IOException e) {
            LOGGER.error("[UVPP] Failed to delete stale world dir: {}", e.getMessage());
        }

        try (InputStream probe = WorldTemplateManager.class.getResourceAsStream(arena.world)) {
            if (probe == null) {
                LOGGER.warn("[UVPP] Missing bundled world {}", arena.world);
                return false;
            }
        } catch (IOException ignored) {
            // getResourceAsStream already reported absence through null.
        }

        LOGGER.info("[UVPP] Extracting arena world {} to {}", arena.world, savesDir);
        try {
            extractResourceZip(arena.world, savesDir);
            Path extractedDir = findExtractedWorldDir(savesDir, arena.save_name);
            if (extractedDir == null) {
                LOGGER.error("[UVPP] Could not locate extracted world for {}", arena.world);
                return false;
            }
            if (!extractedDir.equals(targetDir)) {
                if (Files.exists(targetDir)) {
                    deleteDirectory(targetDir);
                }
                Files.move(extractedDir, targetDir);
            }
            if (!Files.exists(targetDir.resolve("level.dat"))) {
                LOGGER.error("[UVPP] Extracted world missing level.dat: {}", targetDir);
                return false;
            }
            LOGGER.info("[UVPP] Arena world installed at {}", targetDir);
            return true;
        } catch (Exception e) {
            LOGGER.error("[UVPP] Failed to extract arena world {}: {}", arena.world, e.getMessage(), e);
            return false;
        }
    }

    public static void loadArenaWorld(ContentData.ArenaDef arena) {
        MinecraftClient client = MinecraftClient.getInstance();
        LOGGER.info("[UVPP] Loading arena world: {}", arena.save_name);
        client.createIntegratedServerLoader().start(arena.save_name, () ->
                LOGGER.warn("[UVPP] World load cancelled or failed for {}", arena.save_name));
    }

    /** True when the integrated server is already running this arena's save. */
    public static boolean isCurrentWorld(MinecraftClient client, ContentData.ArenaDef arena) {
        if (client == null || arena == null) {
            return false;
        }
        MinecraftServer server = client.getServer();
        if (server == null) {
            return false;
        }
        try {
            Path root = server.getSavePath(WorldSavePath.ROOT);
            return root.getFileName() != null
                    && root.getFileName().toString().equals(arena.save_name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Path findExtractedWorldDir(Path savesDir, String saveName) throws IOException {
        Path direct = savesDir.resolve(saveName);
        if (Files.exists(direct.resolve("level.dat"))) {
            return direct;
        }
        try (var stream = Files.list(savesDir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isDirectory(p) || p.getFileName().toString().equals(saveName)) {
                    continue;
                }
                if (Files.exists(p.resolve("level.dat"))) {
                    return p;
                }
            }
        }
        return null;
    }

    private static void extractResourceZip(String resourcePath, Path destDir) throws IOException {
        try (InputStream is = WorldTemplateManager.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IOException("Resource not found: " + resourcePath);
            }
            try (ZipInputStream zis = new ZipInputStream(is)) {
                ZipEntry entry;
                byte[] buffer = new byte[8192];
                while ((entry = zis.getNextEntry()) != null) {
                    String entryName = entry.getName().replace('\\', '/');
                    if (entryName.contains("..")) {
                        LOGGER.warn("[UVPP] Skipping suspicious zip entry: {}", entryName);
                        continue;
                    }
                    Path entryPath = destDir.resolve(entryName).normalize();
                    if (!entryPath.startsWith(destDir.normalize())) {
                        LOGGER.warn("[UVPP] Skipping zip entry outside dest: {}", entryName);
                        continue;
                    }
                    if (entry.isDirectory()) {
                        Files.createDirectories(entryPath);
                    } else {
                        Files.createDirectories(entryPath.getParent());
                        try (var out = Files.newOutputStream(entryPath)) {
                            int len;
                            while ((len = zis.read(buffer)) > 0) {
                                out.write(buffer, 0, len);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }
        }
    }

    private static void deleteDirectory(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException e) {
                    LOGGER.warn("[UVPP] Failed to delete {}: {}", path, e.getMessage());
                }
            });
        }
    }
}
