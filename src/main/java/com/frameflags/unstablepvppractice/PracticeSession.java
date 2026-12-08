package com.frameflags.unstablepvppractice;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import net.minecraft.util.WorldSavePath;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-authoritative practice session: owns the timer, soldiers and victory detection. */
public final class PracticeSession {
    private static final Map<UUID, PracticeSession> SESSIONS = new HashMap<>();
    private static final int MISSING_ENTITY_GRACE_TICKS = 100;
    private static final int WIN_GRACE_TICKS = 40;

    private final ServerPlayerEntity player;
    private final int levelId;
    private final int mapId;
    private final String kitId;
    private final Set<UUID> soldiers = new HashSet<>();
    private final Map<UUID, Integer> missingTicks = new HashMap<>();
    private int ticks;
    private boolean finished;

    private PracticeSession(ServerPlayerEntity player, int levelId, int mapId, String kitId) {
        this.player = player;
        this.levelId = levelId;
        this.mapId = mapId;
        this.kitId = kitId;
    }

    public static void start(ServerPlayerEntity player, int levelId, int mapId, String kitId) {
        KitDefinition kit = PracticeContent.kit(kitId);
        if (kit == null) {
            player.sendMessage(Text.literal("[Unstable PVP Practice] Unknown kit: " + kitId), false);
            return;
        }

        // New flow: levelId encodes FightMode (1..4) from KitSelectionScreen.
        // Legacy flow: levelId may be a levels.json id.
        FightMode mode = FightMode.fromId(levelId);
        ContentData.LevelDef level = createLevelFromMode(mode, FightType.fromId(mapId));
        ContentData.LevelDef legacy = PracticeContent.level(levelId);
        // If this looks like a legacy levels.json id outside 1..4, prefer legacy.
        if ((levelId < 1 || levelId > FightMode.values().length) && legacy != null) {
            level = legacy;
        }
        if (level == null) {
            player.sendMessage(Text.literal("[Unstable PVP Practice] Unknown level/mode."), false);
            return;
        }

        ServerWorld world = player.getServerWorld();
        FightType fightType = FightType.fromId(mapId);
        MapProfile profile = MapProfile.forType(fightType);
        boolean isBundledFightWorld = isBundledFightWorld(world);

        double playerX, playerY, playerZ, botBaseX, botBaseZ, botY;
        if (isBundledFightWorld) {
            int anchorX = world.getSpawnPos().getX();
            int anchorY = world.getSpawnPos().getY();
            int anchorZ = world.getSpawnPos().getZ();
            if (!profile.useWorldSpawnFallback()) {
                anchorX = profile.playerSpawnX();
                anchorY = profile.playerSpawnY();
                anchorZ = profile.playerSpawnZ();
            }
            int safeY = findSafeY(world, anchorX, anchorY, anchorZ);
            if (profile.useWorldSpawnFallback()) {
                playerX = anchorX + 0.5;
                playerY = safeY;
                playerZ = anchorZ - 8.0;
                botBaseX = anchorX + 0.5;
                botBaseZ = anchorZ + 8.0;
                botY = safeY;
            } else {
                playerX = profile.playerSpawnX() + 0.5;
                playerY = findSafeY(world, profile.playerSpawnX(), profile.playerSpawnY(), profile.playerSpawnZ());
                playerZ = profile.playerSpawnZ() + 0.5;
                botBaseX = profile.botSpawnX() + 0.5;
                botBaseZ = profile.botSpawnZ() + 0.5;
                botY = findSafeY(world, profile.botSpawnX(), profile.botSpawnY(), profile.botSpawnZ());
            }
            UnstablePVPPractice.LOGGER.info("[USP] Bundled fight world detected; anchoring at player({}, {}, {}) bot({}, {}, {})",
                    playerX, playerY, playerZ, botBaseX, botY, botBaseZ);
        } else {
            ArenaManager.prepare(world, mapId);
            playerX = ArenaManager.CENTER_X;
            playerY = ArenaManager.FLOOR_Y + 1;
            playerZ = ArenaManager.CENTER_Z - 8;
            botBaseX = ArenaManager.CENTER_X;
            botBaseZ = ArenaManager.CENTER_Z + 8;
            botY = ArenaManager.FLOOR_Y + 1;
        }

        player.teleport(world, playerX, playerY, playerZ, 0.0f, 0.0f);
        SoldierFactory.applyKit(player, kit);

        // Clean up any previous session for this player.
        PracticeSession old = SESSIONS.remove(player.getUuid());
        if (old != null) {
            old.discardSoldiers(world);
        }
        // Also clear leftover tagged soldiers near the arena to avoid stale wins.
        clearTaggedSoldiers(world, botBaseX, botY, botBaseZ, 128.0);

        PracticeSession session = new PracticeSession(player, levelId, mapId, kitId);
        session.spawn(world, level, botBaseX, botBaseZ, botY);
        SESSIONS.put(player.getUuid(), session);

        player.sendMessage(Text.literal("[Unstable PVP Practice] " + level.name + " | kit=" + kit.name() + " | bots=" + session.soldiers.size()), false);
        UnstablePVPPractice.LOGGER.info("USP_SESSION_START: mode={} fight={} kit={} soldiers={} bundled={}",
                levelId, mapId, kitId, session.soldiers.size(), isBundledFightWorld);
    }

    private static boolean isBundledFightWorld(ServerWorld world) {
        String levelName = world.getServer().getSaveProperties().getLevelName();
        if (levelName != null) {
            String lower = levelName.toLowerCase();
            if (lower.contains("neth pot") || lower.contains("nethpot") || lower.contains("unstablesmp_nethpot")
                    || lower.contains("unstablesmp_lawfight") || lower.contains("unstablesmp_nullfight")) {
                return true;
            }
        }
        try {
            java.nio.file.Path root = world.getServer().getSavePath(WorldSavePath.ROOT);
            String folder = root.getFileName() == null ? "" : root.getFileName().toString().toLowerCase();
            if (folder.contains("unstablesmp_nethpot")
                    || folder.contains("neth pot") || folder.contains("nethpot")) {
                return true;
            }
        } catch (Exception ignored) {
            // Fall through to false; detection is best-effort.
        }
        return false;
    }

    private static int findSafeY(ServerWorld world, int x, int hintY, int z) {
        net.minecraft.util.math.BlockPos.Mutable pos = new net.minecraft.util.math.BlockPos.Mutable(x, hintY, z);
        int top = Math.min(world.getTopY() - 2, hintY + 64);
        int bottom = Math.max(world.getBottomY() + 1, hintY - 64);
        // Prefer first air space with solid ground at or above hint.
        for (int y = hintY; y <= top; y++) {
            pos.set(x, y, z);
            net.minecraft.util.math.BlockPos below = pos.down();
            if (world.getBlockState(pos).isAir()
                    && world.getBlockState(pos.up()).isAir()
                    && world.getBlockState(below).isSolidBlock(world, below)) {
                return y;
            }
        }
        for (int y = hintY - 1; y >= bottom; y--) {
            pos.set(x, y, z);
            net.minecraft.util.math.BlockPos below = pos.down();
            if (world.getBlockState(pos).isAir()
                    && world.getBlockState(pos.up()).isAir()
                    && world.getBlockState(below).isSolidBlock(world, below)) {
                return y;
            }
        }
        return hintY;
    }

    private void spawn(ServerWorld world, ContentData.LevelDef level, double botBaseX, double botBaseZ, double botY) {
        int index = 0;
        int total = totalCount(level);
        for (ContentData.WaveDef wave : level.waves) {
            for (int i = 0; i < wave.count; i++) {
                // Spread bots in a line/arc on their side
                double spread = (index - (total - 1) / 2.0) * 1.5;
                double x = botBaseX + spread;
                double z = botBaseZ + (index % 3) * 2.0; // slight depth variation
                // Keep within reasonable bounds
                x = Math.max(botBaseX - 30, Math.min(botBaseX + 30, x));
                z = Math.max(botBaseZ - 5, Math.min(botBaseZ + 20, z));
                LivingEntity soldier = SoldierFactory.spawnSoldier(world, wave.kind, x, botY, z, FightType.fromId(mapId));
                soldiers.add(soldier.getUuid());
                index++;
            }
        }
    }

    private static int totalCount(ContentData.LevelDef level) {
        int total = 0;
        for (ContentData.WaveDef wave : level.waves) {
            total += wave.count;
        }
        return total;
    }

    private void discardSoldiers(ServerWorld world) {
        for (UUID id : soldiers) {
            Entity e = world.getEntity(id);
            if (e != null) e.discard();
        }
        soldiers.clear();
        missingTicks.clear();
    }

    private static void clearTaggedSoldiers(ServerWorld world, double x, double y, double z, double radius) {
        Box box = new Box(x - radius, y - 64, z - radius, x + radius, y + 128, z + radius);
        for (Entity e : world.getOtherEntities(null, box, ent -> ent.getCommandTags().contains(SoldierFactory.SOLDIER_TAG))) {
            e.discard();
        }
    }

    private static ContentData.LevelDef createLevelFromMode(FightMode mode, FightType fightType) {
        ContentData.LevelDef def = new ContentData.LevelDef();
        def.id = mode.ordinal() + 1;
        def.name = mode.displayName + " " + fightType.displayName;
        def.description = "Fight " + mode.botCount + " bots (" + fightType.displayName + ")";
        def.waves = new java.util.ArrayList<>();
        int remaining = Math.max(1, mode.botCount);
        // Bosses for big modes; keep counts sane for runtime.
        if (mode == FightMode.ONE_V_THOUSAND) {
            ContentData.WaveDef boss = new ContentData.WaveDef();
            boss.kind = "null";
            boss.count = 1;
            def.waves.add(boss);
            remaining -= 1;
        }
        if (mode == FightMode.ONE_V_HUNDRED || mode == FightMode.ONE_V_THOUSAND) {
            ContentData.WaveDef elite = new ContentData.WaveDef();
            elite.kind = "elite";
            elite.count = mode == FightMode.ONE_V_THOUSAND ? 25 : 10;
            elite.count = Math.min(elite.count, Math.max(0, remaining));
            if (elite.count > 0) {
                def.waves.add(elite);
                remaining -= elite.count;
            }
        }
        ContentData.WaveDef normal = new ContentData.WaveDef();
        normal.kind = "normal";
        normal.count = Math.max(0, remaining);
        if (normal.count > 0) def.waves.add(normal);
        return def;
    }

    public static void tick(MinecraftServer server) {
        // Suppress natural hostiles, but never touch our tagged soldiers.
        if (server.getTicks() % 100 == 0) {
            Box everything = new Box(-30_000_000, -64, -30_000_000, 30_000_000, 320, 30_000_000);
            for (ServerWorld world : server.getWorlds()) {
                for (HostileEntity hostile : world.getEntitiesByClass(HostileEntity.class, everything,
                        entity -> !entity.getCommandTags().contains(SoldierFactory.SOLDIER_TAG))) {
                    hostile.discard();
                }
            }
        }

        // Drive pragmatic combat AI for tagged practice bots.
        for (ServerWorld world : server.getWorlds()) {
            BotBrain.tick(world);
        }

        Iterator<Map.Entry<UUID, PracticeSession>> sessions = SESSIONS.entrySet().iterator();
        while (sessions.hasNext()) {
            PracticeSession session = sessions.next().getValue();
            if (session.player.isRemoved() || !session.player.isAlive()) {
                sessions.remove();
                continue;
            }
            session.tickOne(server);
        }
    }

    private void tickOne(MinecraftServer server) {
        if (finished) {
            return;
        }
        ticks++;

        Iterator<UUID> iterator = soldiers.iterator();
        while (iterator.hasNext()) {
            UUID id = iterator.next();
            Entity soldier = player.getServerWorld().getEntity(id);
            if (soldier != null && soldier.isAlive()) {
                missingTicks.remove(id);
                continue;
            }
            // A missing entity can mean "unloaded chunk" or "not spawned yet in edge cases".
            // Do not count it as dead until it has been missing for a grace period.
            int missing = missingTicks.getOrDefault(id, 0) + 1;
            if (soldier == null && missing < MISSING_ENTITY_GRACE_TICKS) {
                missingTicks.put(id, missing);
                continue;
            }
            missingTicks.remove(id);
            iterator.remove();
        }

        if (soldiers.isEmpty() && ticks >= WIN_GRACE_TICKS) {
            finished = true;
            ServerPlayNetworking.send(player, new PracticeNetworking.WinPayload(levelId, mapId, kitId, ticks));
            UnstablePVPPractice.LOGGER.info("USP_SESSION_WIN: level={} ticks={} seconds={}",
                    levelId, ticks, String.format("%.2f", ticks / 20.0));
        }
    }
}
