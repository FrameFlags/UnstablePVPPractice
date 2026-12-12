package com.frameflags.unstablepvppractice;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative practice match: owns the timer, the opponent roster,
 * pause/resume, victory/defeat and the durable snapshot that lets a paused
 * match survive leaving the world.
 *
 * <p>Only one match runs per server at a time. That keeps the shared PrimeBot
 * respawn setting and the arena region unambiguous.</p>
 */
public final class PracticeSession {
    public static final int MAX_BOTS = 20;
    public static final int DEFAULT_BOTS = 3;
    private static final int MISSING_BOT_GRACE_TICKS = 100;
    private static final int WIN_GRACE_TICKS = 40;
    private static final String LOG = "[Unstable PVP Practice] ";
    /** Grace period before a restored match resumes on its own. */
    private static final int AUTO_RESUME_DELAY_TICKS = 60;

    public enum State { RUNNING, PAUSED, WON, FINISHED }

    private static final Map<UUID, PracticeSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, NbtCompound> PENDING_RESTORE = new HashMap<>();
    private static boolean installed;
    private static boolean respawnSettingSaved;
    private static boolean previousRespawnSetting = true;

    private final UUID playerId;
    private final String arenaId;
    private final String kitId;
    private final String difficulty;
    private final int initialBotCount;
    private final Set<UUID> aliveBots = new LinkedHashSet<>();
    private final Map<UUID, String> botNames = new LinkedHashMap<>();
    private final Map<UUID, Vec3d> botPositions = new LinkedHashMap<>();
    private long autoResumeTick = -1L;
    private final Map<UUID, Integer> missingSince = new HashMap<>();
    private NbtCompound savedPlayer;
    private MinecraftServer server;
    private int ticks;
    private int defeatedBots;
    private State state = State.RUNNING;
    private boolean usingFallbackMobs;
    private boolean restorePending;
    private boolean cleanedUp;

    private PracticeSession(UUID playerId, String arenaId, String kitId, String difficulty,
                            int initialBotCount, NbtCompound savedPlayer) {
        this.playerId = playerId;
        this.arenaId = arenaId;
        this.kitId = kitId;
        this.difficulty = PracticeContent.isValidDifficulty(difficulty) ? difficulty : "expert";
        this.initialBotCount = initialBotCount;
        this.savedPlayer = savedPlayer == null ? new NbtCompound() : savedPlayer;
    }

    // ── Wiring ──────────────────────────────────────────────────────────

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) ->
                onLivingDeath(entity));
        // A paused match is a real truce: neither side can take damage while
        // the timer is stopped, even though the server keeps ticking.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            for (PracticeSession session : SESSIONS.values()) {
                if (session.state != State.PAUSED) {
                    continue;
                }
                if (entity.getUuid().equals(session.playerId)
                        || session.aliveBots.contains(entity.getUuid())) {
                    return false;
                }
            }
            return true;
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                onRespawn(newPlayer));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                onDisconnect(handler.player));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                onJoin(handler.player));
        ServerLifecycleEvents.SERVER_STOPPING.register(PracticeSession::onServerStopping);
    }

    // ── Start ───────────────────────────────────────────────────────────

    public static void start(ServerPlayerEntity player, String arenaId, String kitId,
                             int botCount, String difficulty) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);
        KitDefinition kit = PracticeContent.kit(kitId);
        if (arena == null) {
            message(player, "Unknown arena: " + arenaId);
            return;
        }
        if (kit == null) {
            message(player, "Unknown kit: " + kitId);
            return;
        }
        if (SESSIONS.containsKey(player.getUuid())) {
            message(player, "You already have a match. Press P to resume or stop it.");
            return;
        }
        if (PracticeSessionStore.get(server).get(player.getUuid()) != null) {
            // Play always creates a new game: discard the saved paused
            // session instead of blocking (and spamming) forever.
            PracticeSessionStore.get(server).remove(player.getUuid());
            message(player, "Discarded the saved paused match - starting fresh.");
        }
        if (!SESSIONS.isEmpty()) {
            message(player, "Another match is already running in this world.");
            return;
        }
        if (!player.isAlive()) {
            // Respawn through the player manager - the same call the vanilla
            // Respawn button triggers. requestRespawn alone left the death
            // screen up, so the client retried every tick (chat spam plus
            // constant world pausing).
            server.execute(() -> {
                if (!player.isRemoved()) {
                    player.getServer().getPlayerManager().respawnPlayer(player, true, net.minecraft.entity.Entity.RemovalReason.KILLED);
                }
            });
            message(player, "Respawning you - start the match again.");
            return;
        }

        int count = Math.max(1, Math.min(MAX_BOTS, botCount));
        ServerWorld world = player.getServerWorld();
        NbtCompound saved = capturePlayer(player);

        Vec3d spawn = arenaSpawn(world, arena);
        if (spawn == null) {
            message(player, "Could not find a safe surface spot for this arena.");
            return;
        }
        List<Vec3d> botSpawns = ArenaManager.planBotSpawns(world, spawn, player.getYaw(), count);
        if (botSpawns == null) {
            message(player, "Not enough safe surface space for " + count
                    + " bots within 50 blocks. Try fewer bots.");
            return;
        }

        if (arena.border_radius != null) {
            world.getWorldBorder().setCenter(spawn.x, spawn.z);
            world.getWorldBorder().setSize(arena.border_radius * 2.0);
        }
        player.teleport(world, spawn.x, spawn.y, spawn.z, 0.0f, 0.0f);
        clearArenaDrops(world, spawn);
        KitApplier.apply(player, kit);

        PracticeSession session = new PracticeSession(
                player.getUuid(), arenaId, kitId, difficulty, count, saved);
        session.server = server;

        if (PrimeBotAdapter.available(server)) {
            for (int i = 0; i < count; i++) {
                String name = "PVPBot" + (i + 1);
                PrimeBotAdapter.SpawnResult one = PrimeBotAdapter.spawnBot(
                        server, world, player, name, botSpawns.get(i), kitId, session.difficulty);
                if (!one.ok()) {
                    session.removeMatchBots(server);
                    restoreNow(player, saved);
                    message(player, "Could not start match: " + one.detail());
                    return;
                }
                UUID id = one.botIds().get(0);
                session.aliveBots.add(id);
                session.botNames.put(id, name);
                session.botPositions.put(id, botSpawns.get(i));
            }
            // Readiness gate: never start a match with a bot that failed to
            // initialize properly.
            for (UUID id : session.aliveBots) {
                if (PrimeBotAdapter.isDefeated(server, id)) {
                    session.removeMatchBots(server);
                    restoreNow(player, saved);
                    message(player, "A bot failed to initialize. Match cancelled.");
                    return;
                }
            }
        } else {
            session.spawnFallbackMobs(world, botSpawns);
            message(player, "PrimeBot is unavailable; spawned practice soldiers instead.");
        }

        session.saveRespawnSetting(server);
        SESSIONS.put(player.getUuid(), session);
        session.persist(server, "RUNNING");
        session.sendStatus(player);
        message(player, "Match started: " + arena.name + " | kit=" + kit.name()
                + " | bots=" + count + " | pause any time with P");
        UnstablePVPPractice.LOGGER.info("UVPP_SESSION_START: arena={} kit={} bots={} primebot={}",
                arenaId, kitId, count, !session.usingFallbackMobs);
        FightRecorder.start(server, "practice-" + arenaId + "-" + kitId + "-" + difficulty);
    }

    private void spawnFallbackMobs(ServerWorld world, List<Vec3d> positions) {
        usingFallbackMobs = true;
        for (int i = 0; i < positions.size(); i++) {
            Vec3d pos = positions.get(i);
            LivingEntity soldier = SoldierFactory.spawnSoldier(
                    world, "normal", pos.x, pos.y, pos.z, FightType.NETH_POT);
            if (soldier == null) {
                continue;
            }
            aliveBots.add(soldier.getUuid());
            botNames.put(soldier.getUuid(), "Soldier" + (i + 1));
            botPositions.put(soldier.getUuid(), pos);
        }
    }

    // ── Pause / resume / stop ───────────────────────────────────────────

    public static void setPaused(ServerPlayerEntity player, boolean paused) {
        PracticeSession session = SESSIONS.get(player.getUuid());
        if (session == null || session.state == State.FINISHED) {
            message(player, "No active match.");
            return;
        }
        if (session.state == State.WON) {
            message(player, "This match is already won - press Stop Game to finish it.");
            return;
        }
        if (paused && session.state == State.RUNNING) {
            session.autoResumeTick = -1L;
            session.state = State.PAUSED;
            session.applyPause(true);
            session.persist(player.getServer(), "PAUSED");
            session.sendStatus(player);
            message(player, "Match paused. Resume any time with P.");
        } else if (!paused && session.state == State.PAUSED) {
            session.state = State.RUNNING;
            session.applyPause(false);
            session.persist(player.getServer(), "RUNNING");
            session.sendStatus(player);
            message(player, "Match resumed.");
        }
    }

    public static void stop(ServerPlayerEntity player, boolean notify) {
        PracticeSession session = SESSIONS.get(player.getUuid());
        if (session == null) {
            if (notify) {
                message(player, "No active match.");
            }
            return;
        }
        session.state = State.FINISHED;
        session.practiceCleanup(player.getServer(), player, true);
        if (notify) {
            message(player, "Match stopped. Your inventory was restored.");
        }
    }

    private void applyPause(boolean paused) {
        if (server == null) {
            return;
        }
        if (usingFallbackMobs) {
            ServerWorld world = server.getWorld(botWorldKey());
            if (world != null) {
                for (UUID id : aliveBots) {
                    Entity entity = world.getEntity(id);
                    if (entity instanceof MobEntity mob) {
                        mob.setAiDisabled(paused);
                    }
                }
            }
        } else if (paused) {
            PrimeBotAdapter.pause(server, aliveBots);
        } else {
            PrimeBotAdapter.resume(server, aliveBots);
        }
    }

    private RegistryKey<World> botWorldKey() {
        Identifier dim = Identifier.tryParse(savedPlayer.getString("dimension"));
        return RegistryKey.of(RegistryKeys.WORLD,
                dim == null ? World.OVERWORLD.getValue() : dim);
    }

    // ── Tick ────────────────────────────────────────────────────────────

    public static void tick(MinecraftServer server) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        for (PracticeSession session : new ArrayList<>(SESSIONS.values())) {
            session.tickOne(server);
        }
        if (server.getTicks() % 100 == 0) {
            suppressHostiles(server);
        }
    }

    private void tickOne(MinecraftServer server) {
        ServerPlayerEntity player = server.getPlayerManager().getPlayer(playerId);
        if (player == null || player.isRemoved()) {
            suspendForDisconnect(server);
            return;
        }
        if (!player.isAlive() && state == State.RUNNING) {
            defeat(server, player);
            return;
        }
        if (state == State.PAUSED && autoResumeTick >= 0 && server.getTicks() >= autoResumeTick) {
            autoResumeTick = -1L;
            state = State.RUNNING;
            applyPause(false);
            persist(server, "RUNNING");
            sendStatus(player);
            message(player, "Match auto-resumed.");
        }
        if (state != State.RUNNING) {
            return;
        }

        ticks++;

        for (UUID id : new ArrayList<>(aliveBots)) {
            if (PrimeBotAdapter.isDefeated(server, id)) {
                int since = missingSince.computeIfAbsent(id, key -> ticks);
                if (ticks - since >= MISSING_BOT_GRACE_TICKS) {
                    markDefeated(id);
                }
            } else {
                missingSince.remove(id);
            }
        }

        if (ticks % 20 == 0) {
            sendStatus(player);
        }

        if (aliveBots.isEmpty() && ticks >= WIN_GRACE_TICKS) {
            win(server, player);
        }
    }

    private void markDefeated(UUID id) {
        if (!aliveBots.remove(id)) {
            return;
        }
        defeatedBots++;
        missingSince.remove(id);
        ServerPlayerEntity player = server == null ? null
                : server.getPlayerManager().getPlayer(playerId);
        if (player != null) {
            sendStatus(player);
        }
        if (server != null) {
            persist(server, state == State.WON ? "WON"
                    : state == State.PAUSED ? "PAUSED" : "RUNNING");
        }
    }

    /**
     * Victory is a durable, non-terminal state: the timer stops and the
     * announcement plays, but the session (and the original inventory
     * snapshot) stays until the player stops it from the P menu.
     */
    private void win(MinecraftServer server, ServerPlayerEntity player) {
        if (state != State.RUNNING) {
            return;
        }
        state = State.WON;
        announceVictory(player);
        FightRecorder.stopAndAnalyze(server, player.getName().getString(), "win");
        persist(server, "WON");
        sendStatus(player);
        removeMatchBots(server);
        restoreRespawnSetting(server);
    }

    private void announceVictory(ServerPlayerEntity player) {
        int seconds = ticks / 20;
        String time = String.format("%02d:%02d", seconds / 60, seconds % 60);
        player.networkHandler.sendPacket(new TitleS2CPacket(Text.literal("VICTORY!")));
        player.networkHandler.sendPacket(new SubtitleS2CPacket(
                Text.literal("Cleared " + initialBotCount + " opponents in " + time)));
        player.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 70, 20));
        message(player, "Congratulations! All " + initialBotCount + " opponents defeated in "
                + time + ". Press P when you are ready to stop the match.");
    }

    private void defeat(MinecraftServer server, ServerPlayerEntity player) {
        state = State.FINISHED;
        FightRecorder.stopAndAnalyze(server, player.getName().getString(), "defeat");
        restorePending = true;
        PENDING_RESTORE.put(playerId, savedPlayer);
        // Keep the snapshot so the original inventory survives a crash between
        // death and respawn; it is deleted once the restart completes.
        NbtCompound snapshot = toNbt();
        snapshot.putString("state", "RESTORE_PENDING");
        snapshot.putBoolean("restorePending", true);
        PracticeSessionStore.get(server).put(playerId, snapshot);
        ServerPlayNetworking.send(player,
                new PracticeNetworking.DefeatPayload(arenaId, kitId, ticks));
        removeMatchBots(server);
        restoreRespawnSetting(server);
        sendInactiveStatus(player);
        SESSIONS.remove(playerId);
    }

    private void suspendForDisconnect(MinecraftServer server) {
        if (state == State.FINISHED) {
            SESSIONS.remove(playerId);
            return;
        }
        // A won match keeps its WON state so rejoining never respawns bots.
        if (state != State.WON) {
            state = State.PAUSED;
        }
        if (server != null) {
            persist(server, state == State.WON ? "WON" : "PAUSED");
            removeMatchBots(server);
            restoreRespawnSetting(server);
            FightRecorder.stop(server, "disconnect");
        }
        SESSIONS.remove(playerId);
    }

    // ── Events ─────────────────────────────────────────────────────────

    private static void onLivingDeath(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        UUID id = entity.getUuid();
        for (PracticeSession session : new ArrayList<>(SESSIONS.values())) {
            if (session.aliveBots.contains(id)) {
                session.markDefeated(id);
                return;
            }
        }
    }

    private static void onRespawn(ServerPlayerEntity player) {
        NbtCompound saved = PENDING_RESTORE.remove(player.getUuid());
        if (saved != null) {
            restoreNow(player, saved);
            MinecraftServer server = player.getServer();
            if (server != null) {
                PracticeSessionStore.get(server).remove(player.getUuid());
            }
        }
    }

    private static void onDisconnect(ServerPlayerEntity player) {
        if (player == null) {
            return;
        }
        PracticeSession session = SESSIONS.get(player.getUuid());
        if (session == null || session.state == State.FINISHED) {
            return;
        }
        session.suspendForDisconnect(player.getServer());
    }

    private static void onJoin(ServerPlayerEntity player) {
        if (player == null) {
            return;
        }
        if (!player.isAlive()) {
            // Join while dead (left on the death screen): respawn immediately
            // so the player never lands in the arena dead, and never resume a
            // stored match on top of it.
            player.getServer().execute(() -> {
                if (!player.isRemoved()) {
                    player.getServer().getPlayerManager().respawnPlayer(player, true, net.minecraft.entity.Entity.RemovalReason.KILLED);
                }
            });
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        PracticeSessionStore store = PracticeSessionStore.get(server);
        NbtCompound snapshot = store.get(player.getUuid());
        if (snapshot == null) {
            return;
        }
        // Let the join finish before spawning fake players or moving the player.
        server.execute(() -> restoreSavedMatch(server, player, snapshot));
    }

    private static void restoreSavedMatch(MinecraftServer server, ServerPlayerEntity player,
                                          NbtCompound snapshot) {
        if (player == null || player.isRemoved()) {
            return;
        }
        PracticeSessionStore store = PracticeSessionStore.get(server);
        NbtCompound saved = snapshot.getCompound("savedPlayer");
        if (snapshot.getBoolean("restorePending")
                || "RESTORE_PENDING".equals(snapshot.getString("state"))) {
            restoreNow(player, saved);
            store.remove(player.getUuid());
            message(player, "Restored your inventory from a finished practice match.");
            return;
        }

        // A won match carries no bots and needs no teleport, so it can be
        // stopped from any world. Paused/running matches must be restored in
        // the world where they were played.
        boolean won = "WON".equals(snapshot.getString("state"));
        if (!won) {
            String savedDim = saved.getString("dimension");
            String currentDim = player.getServerWorld().getRegistryKey().getValue().toString();
            String savedWorld = saved.getString("world");
            String currentWorld = worldName(server);
            if ((!savedDim.isEmpty() && !savedDim.equals(currentDim))
                    || (!savedWorld.isEmpty() && !savedWorld.equals(currentWorld))) {
                message(player, "You have a paused practice match in another world. Join that world to resume it.");
                return;
            }
        }
        if (SESSIONS.containsKey(player.getUuid()) || !SESSIONS.isEmpty()) {
            message(player, "A paused practice match is saved, but another match is running.");
            return;
        }

        PracticeSession session = fromNbt(player.getUuid(), snapshot);
        session.server = server;
        SESSIONS.put(player.getUuid(), session);
        session.restore(server, player);
    }

    private static void onServerStopping(MinecraftServer server) {
        FightRecorder.stop(server, "shutdown");
        for (PracticeSession session : new ArrayList<>(SESSIONS.values())) {
            if (session.state != State.WON) {
                session.state = State.PAUSED;
            }
            session.persist(server, session.state == State.WON ? "WON" : "PAUSED");
            session.restoreRespawnSetting(server);
        }
        SESSIONS.clear();
    }

    // ── Restore from disk ──────────────────────────────────────────────

    private static PracticeSession fromNbt(UUID playerId, NbtCompound nbt) {
        PracticeSession session = new PracticeSession(
                playerId,
                nbt.getString("arena"),
                nbt.getString("kit"),
                nbt.getString("difficulty"),
                nbt.getInt("initialBots"),
                nbt.getCompound("savedPlayer"));
        session.ticks = nbt.getInt("ticks");
        session.defeatedBots = nbt.getInt("defeated");
        session.state = "WON".equals(nbt.getString("state")) ? State.WON : State.PAUSED;
        // Backward compatibility: a paused snapshot where every opponent was
        // already dead can only mean the win happened right before the save.
        if (session.state != State.WON && session.defeatedBots >= session.initialBotCount) {
            session.state = State.WON;
        }
        return session;
    }

    private void restore(MinecraftServer server, ServerPlayerEntity player) {
        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);
        if (arena == null) {
            PracticeSessionStore.get(server).remove(playerId);
            message(player, "Saved match used an arena that no longer exists; cleared.");
            SESSIONS.remove(playerId);
            return;
        }

        if (state == State.WON) {
            // A won match needs no bots and no teleport: just let the player
            // stop it (and get the original inventory back) when they want.
            sendStatus(player);
            message(player, "Saved victory: " + arena.name
                    + " - press P to stop the match and restore your inventory.");
            return;
        }

        ServerWorld world = player.getServerWorld();
        Vec3d spawn = arenaSpawn(world, arena);
        if (spawn != null) {
            player.teleport(world, spawn.x, spawn.y, spawn.z, 0.0f, 0.0f);
            clearArenaDrops(world, spawn);
        }

        NbtList savedBots = savedPlayer.getList("aliveBots", NbtElement.COMPOUND_TYPE);
        int restored = 0;
        for (int i = 0; i < savedBots.size(); i++) {
            NbtCompound entry = savedBots.getCompound(i);
            String name = entry.getString("name");
            Vec3d pos = new Vec3d(entry.getDouble("x"), entry.getDouble("y"), entry.getDouble("z"));
            PrimeBotAdapter.SpawnResult result = PrimeBotAdapter.spawnBot(
                    server, world, player, name, pos, kitId, difficulty);
            if (!result.ok()) {
                UnstablePVPPractice.LOGGER.warn("UVPP_RESTORE_SPAWN_FAILED: {}", result.detail());
                continue;
            }
            UUID id = result.botIds().get(0);
            aliveBots.add(id);
            botNames.put(id, name);
            botPositions.put(id, pos);
            restored++;
        }
        if (restored == 0 && !savedBots.isEmpty()) {
            message(player, "Could not rebuild your opponents. Stop the match with P to restore your inventory.");
        }

        saveRespawnSetting(server);
        applyPause(true);
        persist(server, "PAUSED");
        sendStatus(player);
        autoResumeTick = server.getTicks() + AUTO_RESUME_DELAY_TICKS;
        message(player, "Paused match found: " + arena.name + " | bots left=" + aliveBots.size()
                + " | resuming in 3 seconds (press P to stay paused or stop).");
    }

    // ── Cleanup ────────────────────────────────────────────────────────

    /** Removes loot and orbs dropped by earlier matches so the field starts clean. */
    private static void clearArenaDrops(ServerWorld world, Vec3d center) {
        Box area = new Box(center.x - 96.0, world.getBottomY(), center.z - 96.0,
                center.x + 96.0, world.getTopY(), center.z + 96.0);
        for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, area, e -> true)) {
            item.discard();
        }
        for (ExperienceOrbEntity orb : world.getEntitiesByClass(ExperienceOrbEntity.class, area, e -> true)) {
            orb.discard();
        }
    }

    private void removeMatchBots(MinecraftServer server) {
        if (usingFallbackMobs) {
            ServerWorld world = server.getWorld(botWorldKey());
            if (world != null) {
                for (UUID id : aliveBots) {
                    Entity entity = world.getEntity(id);
                    if (entity != null) {
                        entity.discard();
                    }
                }
            }
        } else {
            PrimeBotAdapter.remove(server, aliveBots);
        }
        aliveBots.clear();
        missingSince.clear();
    }

    /** Removes bots/entities, restores player state, clears the saved entry. */
    private void practiceCleanup(MinecraftServer server, ServerPlayerEntity player,
                                 boolean restoreInventory) {
        // Idempotent: a repeated Stop payload must never restore twice.
        if (cleanedUp) {
            return;
        }
        cleanedUp = true;
        SESSIONS.remove(playerId);
        FightRecorder.stopAndAnalyze(server,
                player != null ? player.getName().getString() : "", "stop");
        removeMatchBots(server);
        restoreRespawnSetting(server);
        if (restoreInventory && player != null) {
            if (player.isAlive()) {
                restoreNow(player, savedPlayer);
            } else {
                PENDING_RESTORE.put(playerId, savedPlayer);
            }
        }
        if (server != null) {
            PracticeSessionStore.get(server).remove(playerId);
        }
        if (player != null) {
            sendInactiveStatus(player);
            clearArenaDrops(player.getServerWorld(), player.getPos());
        }
        SESSIONS.remove(playerId);
        restorePending = false;
    }

    private void saveRespawnSetting(MinecraftServer server) {
        if (!respawnSettingSaved) {
            previousRespawnSetting = PrimeBotAdapter.respawnsEnabled(server);
            respawnSettingSaved = true;
        }
        PrimeBotAdapter.setRespawnsEnabled(server, false);
    }

    private void restoreRespawnSetting(MinecraftServer server) {
        if (server != null && respawnSettingSaved) {
            PrimeBotAdapter.setRespawnsEnabled(server, previousRespawnSetting);
            respawnSettingSaved = false;
        }
    }

    private static void suppressHostiles(MinecraftServer server) {
        Box everything = new Box(-30_000_000, -64, -30_000_000, 30_000_000, 320, 30_000_000);
        for (ServerWorld world : server.getWorlds()) {
            for (HostileEntity hostile : world.getEntitiesByClass(HostileEntity.class, everything,
                    entity -> !entity.getCommandTags().contains(SoldierFactory.SOLDIER_TAG))) {
                hostile.discard();
            }
        }
    }

    // ── Player state ──────────────────────────────────────────────────

    private static Vec3d arenaSpawn(ServerWorld world, ContentData.ArenaDef arena) {
        int x = arena.spawn_x != null ? arena.spawn_x : world.getSpawnPos().getX();
        int z = arena.spawn_z != null ? arena.spawn_z : world.getSpawnPos().getZ();
        return ArenaManager.findSurfaceSpot(world, x, z);
    }

    private static NbtCompound capturePlayer(ServerPlayerEntity player) {
        NbtCompound nbt = new NbtCompound();
        PlayerInventory inventory = player.getInventory();
        nbt.put("inventory", inventory.writeNbt(new NbtList()));
        nbt.putInt("selected", inventory.selectedSlot);
        nbt.putDouble("x", player.getX());
        nbt.putDouble("y", player.getY());
        nbt.putDouble("z", player.getZ());
        nbt.putFloat("yaw", player.getYaw());
        nbt.putFloat("pitch", player.getPitch());
        nbt.putString("dimension", player.getServerWorld().getRegistryKey().getValue().toString());
        MinecraftServer server = player.getServer();
        nbt.putString("world", server == null ? "" : worldName(server));
        return nbt;
    }

    /** Save-folder identity: a dimension key alone is shared by every world. */
    private static String worldName(MinecraftServer server) {
        try {
            java.nio.file.Path root = server.getSavePath(net.minecraft.util.WorldSavePath.ROOT);
            return root.getFileName() == null ? "" : root.getFileName().toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static void restoreNow(ServerPlayerEntity player, NbtCompound saved) {
        if (saved == null || !saved.contains("inventory", NbtElement.LIST_TYPE)) {
            return;
        }
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        inventory.readNbt(saved.getList("inventory", NbtElement.COMPOUND_TYPE));
        inventory.selectedSlot = Math.max(0, Math.min(8, saved.getInt("selected")));
        player.currentScreenHandler.sendContentUpdates();

        MinecraftServer server = player.getServer();
        if (server != null) {
            Identifier dim = Identifier.tryParse(saved.getString("dimension"));
            ServerWorld target = dim == null ? null
                    : server.getWorld(RegistryKey.of(RegistryKeys.WORLD, dim));
            if (target != null) {
                player.teleport(target, saved.getDouble("x"), saved.getDouble("y"),
                        saved.getDouble("z"), saved.getFloat("yaw"), saved.getFloat("pitch"));
            }
        }
    }

    // ── Persistence ────────────────────────────────────────────────────

    private void persist(MinecraftServer server, String stateName) {
        if (server == null) {
            return;
        }
        NbtCompound nbt = toNbt();
        nbt.putString("state", stateName);
        nbt.putBoolean("restorePending", restorePending);
        PracticeSessionStore.get(server).put(playerId, nbt);
    }

    private NbtCompound toNbt() {
        NbtCompound nbt = new NbtCompound();
        nbt.putString("arena", arenaId);
        nbt.putString("kit", kitId);
        nbt.putString("difficulty", difficulty);
        nbt.putInt("initialBots", initialBotCount);
        nbt.putInt("defeated", defeatedBots);
        nbt.putInt("ticks", ticks);
        nbt.putString("state", state.name());

        NbtList list = new NbtList();
        for (UUID id : aliveBots) {
            NbtCompound entry = new NbtCompound();
            entry.putString("name", botNames.getOrDefault(id, "PVPBot1"));
            Vec3d pos = botPositions.getOrDefault(id, Vec3d.ZERO);
            entry.putDouble("x", pos.x);
            entry.putDouble("y", pos.y);
            entry.putDouble("z", pos.z);
            list.add(entry);
        }
        savedPlayer.put("aliveBots", list);
        nbt.put("savedPlayer", savedPlayer);
        return nbt;
    }

    // ── Messaging ─────────────────────────────────────────────────────

    private void sendStatus(ServerPlayerEntity player) {
        ServerPlayNetworking.send(player, new PracticeNetworking.StatusPayload(
                true, state == State.PAUSED, state == State.WON, arenaId, kitId, difficulty,
                aliveBots.size(), initialBotCount, defeatedBots, ticks));
    }

    private void sendInactiveStatus(ServerPlayerEntity player) {
        ServerPlayNetworking.send(player, new PracticeNetworking.StatusPayload(
                false, false, false, arenaId, kitId, difficulty, 0, initialBotCount,
                defeatedBots, ticks));
    }

    private static void message(ServerPlayerEntity player, String text) {
        if (player != null) {
            player.sendMessage(Text.literal(LOG + text), false);
        }
    }
}
