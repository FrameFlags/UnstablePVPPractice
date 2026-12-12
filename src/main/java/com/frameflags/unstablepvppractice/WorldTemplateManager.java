package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates each arena's superflat world from the bundled level.dat template and
 * the arena's layer palette, then opens it. One world per arena.
 */
@Environment(EnvType.CLIENT)
public final class WorldTemplateManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("unstablepvppractice");
    private static final String BASE_LEVEL = "/assets/unstablepvppractice/templates/level.dat";

    private WorldTemplateManager() {
    }

    /** Creates the arena save once. Returns true when level.dat is ready. */
    public static boolean ensureArenaWorld(ContentData.ArenaDef arena) {
        if (arena == null || arena.save_name == null) {
            return false;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        Path savesDir = client.getLevelStorage().getSavesDirectory();
        Path targetDir = savesDir.resolve(arena.save_name);

        if (Files.exists(targetDir.resolve("level.dat"))) {
            if (!backupLegacyWorld(targetDir)) {
                LOGGER.info("[UVPP] Arena world already installed at {}", targetDir);
                return true;
            }
        }

        try {
            NbtCompound root = readBaseLevel();
            if (root == null || !root.contains("Data")) {
                return false;
            }
            NbtCompound data = root.getCompound("Data");
            applyArenaSettings(data, arena);
            Files.createDirectories(targetDir);
            NbtIo.writeCompressed(root, targetDir.resolve("level.dat"));
            LOGGER.info("[UVPP] Created superflat arena world {} ({} layers)",
                    targetDir, arena.layers == null ? 0 : arena.layers.size());
            return true;
        } catch (Exception e) {
            LOGGER.error("[UVPP] Failed to create arena world {}: {}", arena.save_name, e.toString(), e);
            return false;
        }
    }

    /**
     * Clears the arena's generated terrain so every match starts on a clean
     * map. Only generated chunks go: level.dat (generator settings, seed),
     * data/ (saved match state) and player data survive.
     */
    public static void resetArenaWorld(ContentData.ArenaDef arena) {
        if (arena == null || arena.save_name == null) {
            return;
        }
        Path targetDir = MinecraftClient.getInstance().getLevelStorage()
                .getSavesDirectory().resolve(arena.save_name);
        // "data" holds SavedData - including this mod's paused-match
        // store - so a renewed arena never restores an old round.
        for (String dir : new String[]{"region", "entities", "poi", "playerdata",
                "advancements", "stats", "data"}) {
            Path path = targetDir.resolve(dir);
            if (!Files.isDirectory(path)) {
                continue;
            }
            try (java.util.stream.Stream<Path> walk = Files.walk(path)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(file -> {
                    try {
                        Files.deleteIfExists(file);
                    } catch (Exception e) {
                        LOGGER.warn("[UVPP] Could not delete {}: {}", file, e.toString());
                    }
                });
            } catch (Exception e) {
                LOGGER.warn("[UVPP] Could not renew {}: {}", path, e.toString());
            }
        }
        // Invalidate only the mod's own saved match state (PracticeSessionStore)
        // instead of wiping data/: unrelated world saved data must survive.
        for (String file : new String[]{"unstablepvppractice.dat", "unstablepvppractice.dat_old"}) {
            try {
                Files.deleteIfExists(targetDir.resolve("data").resolve(file));
            } catch (Exception e) {
                LOGGER.warn("[UVPP] Could not delete data/{}: {}", file, e.toString());
            }
        }
        LOGGER.info("[UVPP] Renewed arena world {}", arena.save_name);
    }

    /**
     * Older builds shipped real maps under the same save names. Move such a
     * world aside (never delete - it may hold a saved match with the player's
     * original inventory) so the superflat arena can be created.
     *
     * @return true when a legacy world was moved away
     */
    private static boolean backupLegacyWorld(Path targetDir) {
        Path levelPath = targetDir.resolve("level.dat");
        try {
            NbtCompound root = NbtIo.readCompressed(levelPath, NbtSizeTracker.ofUnlimitedBytes());
            String levelName = root.getCompound("Data").getString("LevelName");
            if (levelName.startsWith("Unstable PVP - ")) {
                return false;
            }
            Path backup = targetDir.resolveSibling(targetDir.getFileName() + "_oldmap");
            for (int i = 2; Files.exists(backup); i++) {
                backup = targetDir.resolveSibling(targetDir.getFileName() + "_oldmap" + i);
            }
            Files.move(targetDir, backup);
            LOGGER.info("[UVPP] Moved legacy arena world {} to {}", targetDir, backup);
            return true;
        } catch (Exception e) {
            LOGGER.warn("[UVPP] Could not inspect {}: {}", levelPath, e.toString());
            return false;
        }
    }

    private static NbtCompound readBaseLevel() {
        try (InputStream in = WorldTemplateManager.class.getResourceAsStream(BASE_LEVEL)) {
            if (in == null) {
                LOGGER.warn("[UVPP] Missing base level template {}", BASE_LEVEL);
                return null;
            }
            return NbtIo.readCompressed(in, NbtSizeTracker.ofUnlimitedBytes());
        } catch (IOException e) {
            LOGGER.error("[UVPP] Failed to read base level template: {}", e.getMessage());
            return null;
        }
    }

    /** Rewrites the template's save metadata into a clean superflat arena. */
    private static void applyArenaSettings(NbtCompound data, ContentData.ArenaDef arena) {
        int spawnX = arena.spawn_x != null ? arena.spawn_x : 0;
        int spawnY = arena.spawn_y != null ? arena.spawn_y : 21;
        int spawnZ = arena.spawn_z != null ? arena.spawn_z : 0;
        double border = arena.border_radius != null ? arena.border_radius : 1000.0;

        data.putString("LevelName", "Unstable PVP - " + arena.name);
        data.putInt("SpawnX", spawnX);
        data.putInt("SpawnY", spawnY);
        data.putInt("SpawnZ", spawnZ);
        data.putFloat("SpawnAngle", 0.0f);
        data.putInt("GameType", 0);
        data.putBoolean("hardcore", false);
        data.putLong("DayTime", 6000L);
        data.putLong("Time", 6000L);
        data.putBoolean("raining", false);
        data.putBoolean("thundering", false);
        data.putInt("rainTime", 1000000);
        data.putInt("thunderTime", 1000000);
        data.putInt("clearWeatherTime", 1000000);
        data.remove("Player");
        data.remove("ScheduledEvents");

        data.putDouble("BorderCenterX", spawnX + 0.5);
        data.putDouble("BorderCenterZ", spawnZ + 0.5);
        data.putDouble("BorderSize", border * 2.0);
        data.putDouble("BorderSizeLerpTarget", border * 2.0);
        data.putLong("BorderSizeLerpTime", 0L);

        NbtCompound rules = data.getCompound("GameRules");
        rules.putString("doDaylightCycle", "false");
        rules.putString("doWeatherCycle", "false");
        rules.putString("doMobSpawning", "false");
        rules.putString("doFireTick", "false");
        rules.putString("randomTickSpeed", "0");
        rules.putString("spawnRadius", "0");
        data.put("GameRules", rules);

        NbtCompound worldGen = data.getCompound("WorldGenSettings");
        worldGen.putByte("generate_features", (byte) 0);
        NbtCompound dimensions = worldGen.getCompound("dimensions");
        NbtCompound overworld = dimensions.getCompound("minecraft:overworld");
        overworld.put("generator", flatGenerator(arena));
        data.put("WorldGenSettings", worldGen);
    }

    private static NbtCompound flatGenerator(ContentData.ArenaDef arena) {
        NbtCompound generator = new NbtCompound();
        generator.putString("type", "minecraft:flat");

        NbtCompound settings = new NbtCompound();
        NbtList layers = new NbtList();
        List<ContentData.ArenaLayer> source = arena.layers == null ? List.of() : arena.layers;
        // arenas.json lists layers top-down; the generator stacks them bottom-up.
        for (int i = source.size() - 1; i >= 0; i--) {
            ContentData.ArenaLayer layer = source.get(i);
            NbtCompound entry = new NbtCompound();
            entry.putString("block", layer.block);
            entry.putInt("height", layer.height);
            layers.add(entry);
        }
        settings.put("layers", layers);
        settings.putString("biome", arena.biome != null ? arena.biome : "minecraft:plains");
        settings.putByte("features", (byte) 0);
        settings.putByte("lakes", (byte) 0);
        settings.put("structure_overrides", new NbtList());
        generator.put("settings", settings);
        return generator;
    }

    public static void loadArenaWorld(ContentData.ArenaDef arena) {
        MinecraftClient client = MinecraftClient.getInstance();
        LOGGER.info("[UVPP] Loading arena world: {}", arena.save_name);
        client.createIntegratedServerLoader().start(arena.save_name, () -> {
            // A failed load must hand the player a usable screen, never an
            // unclosable black one.
            LOGGER.warn("[UVPP] World load cancelled or failed for {}", arena.save_name);
            client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
        });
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
}
