package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Environment(EnvType.CLIENT)
public final class WorldTemplateManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("unstablepvppractice");
    public static final String NETH_POT_SAVE_NAME = "UnstableSMP_NethPot";

    private WorldTemplateManager() {
    }

    public static String saveNameFor(FightType type) {
        return MapProfile.forType(type).saveName();
    }

    public static String resourceFor(FightType type) {
        return MapProfile.forType(type).templateResource();
    }

    /**
     * Ensures the fight world template is extracted to saves. Returns true if ready.
     */
    public static boolean ensureFightWorld(FightType type) {
        MapProfile profile = MapProfile.forType(type);
        String saveName = profile.saveName();
        String resourcePath = profile.templateResource();
        MinecraftClient client = MinecraftClient.getInstance();
        Path savesDir = client.getLevelStorage().getSavesDirectory();
        Path targetDir = savesDir.resolve(saveName);

        if (Files.exists(targetDir.resolve("level.dat"))) {
            LOGGER.info("[USP] Fight world already exists at {}", targetDir);
            return true;
        }

        try {
            if (Files.exists(targetDir)) {
                deleteDirectory(targetDir);
            }
        } catch (IOException e) {
            LOGGER.error("[USP] Failed to delete existing world dir: {}", e.getMessage());
        }

        try (InputStream probe = WorldTemplateManager.class.getResourceAsStream(resourcePath)) {
            if (probe == null) {
                String dl = profile.downloadUrl();
                if (dl != null && !dl.isBlank()) {
                    LOGGER.warn("[USP] No bundled world template for {} ({}). Download it manually from {} and place as save '{}'.",
                            type, resourcePath, dl, saveName);
                } else {
                    LOGGER.warn("[USP] No bundled world template for {} ({}). Place a save named '{}'.",
                            type, resourcePath, saveName);
                }
                return false;
            }
        } catch (IOException ignored) {
        }

        LOGGER.info("[USP] Extracting fight world template {} to {}", resourcePath, targetDir);
        try {
            extractResourceZip(resourcePath, savesDir);

            Path extractedDir = findExtractedWorldDir(savesDir, saveName);
            if (extractedDir == null) {
                LOGGER.error("[USP] Could not locate extracted world folder for {}", resourcePath);
                return false;
            }

            if (!extractedDir.equals(targetDir)) {
                if (Files.exists(targetDir)) deleteDirectory(targetDir);
                Files.move(extractedDir, targetDir);
            }

            if (!Files.exists(targetDir.resolve("level.dat"))) {
                LOGGER.error("[USP] Extracted world missing level.dat: {}", targetDir);
                return false;
            }

            LOGGER.info("[USP] Fight world extracted successfully to {}", targetDir);
            return true;
        } catch (Exception e) {
            LOGGER.error("[USP] Failed to extract fight world {}: {}", resourcePath, e.getMessage(), e);
            return false;
        }
    }

    private static Path findExtractedWorldDir(Path savesDir, String saveName) throws IOException {
        Path direct = savesDir.resolve(saveName);
        if (Files.exists(direct.resolve("level.dat"))) return direct;
        try (var stream = Files.list(savesDir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (!Files.isDirectory(p)) continue;
                if (p.getFileName().toString().equals(saveName)) continue;
                if (Files.exists(p.resolve("level.dat"))) {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.contains("fight") || name.contains("unstablesmp") || name.contains("practice")) {
                        return p;
                    }
                }
            }
        }
        try (var stream = Files.list(savesDir)) {
            for (Path p : (Iterable<Path>) stream::iterator) {
                if (Files.isDirectory(p) && Files.exists(p.resolve("level.dat")) && !p.getFileName().toString().equals(saveName)) {
                    return p;
                }
            }
        }
        return null;
    }

    public static boolean ensureNethPotWorld() {
        return ensureFightWorld(FightType.NETH_POT);
    }

    public static void loadFightWorld(FightType type) {
        MinecraftClient client = MinecraftClient.getInstance();
        String saveName = saveNameFor(type);
        LOGGER.info("[USP] Loading world: {}", saveName);
        client.createIntegratedServerLoader().start(saveName, () -> {
            LOGGER.warn("[USP] World load cancelled or failed for {}", saveName);
        });
    }

    public static void loadNethPotWorld() {
        loadFightWorld(FightType.NETH_POT);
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
                        LOGGER.warn("[USP] Skipping suspicious zip entry: {}", entryName);
                        continue;
                    }
                    Path entryPath = destDir.resolve(entryName).normalize();
                    if (!entryPath.startsWith(destDir.normalize())) {
                        LOGGER.warn("[USP] Skipping zip entry outside dest: {}", entryName);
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
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            LOGGER.warn("[USP] Failed to delete {}: {}", path, e.getMessage());
                        }
                    });
        }
    }
}
