package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.PrimeBot;
import com.frameflags.unstablepvppractice.primebot.bot.BotLifecycle;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Thin bridge between the practice session and the PrimeBot fake-player AI.
 * Everything that knows about PrimeBot internals lives here.
 */
public final class PrimeBotAdapter {
    private PrimeBotAdapter() {
    }

    public record SpawnResult(boolean ok, List<UUID> botIds, String detail) {
        public static SpawnResult failure(String detail) {
            return new SpawnResult(false, List.of(), detail);
        }
    }

    public static boolean available(MinecraftServer server) {
        return PrimeBot.getManager(server) != null;
    }

    /**
     * Spawns one PrimeBot with the selected practice kit applied.
     */
    public static SpawnResult spawnBot(MinecraftServer server, ServerWorld world,
                                       ServerPlayerEntity player, String name, Vec3d pos,
                                       String practiceKitId) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager == null) {
            return SpawnResult.failure("PrimeBot manager not available");
        }

        TuningRegistry registry = TuningRegistry.active();
        BotProfile profile = registry.profile("expert")
                .orElseGet(() -> registry.profile("default").orElse(null));
        com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition primeKit =
                registry.kit("none").orElse(null);
        if (profile == null || primeKit == null) {
            return SpawnResult.failure("PrimeBot tuning registry is missing its default profile or kit");
        }

        manager.byName(name).ifPresent(existing -> manager.remove(existing.getId()));

        PrimeBotManager.SpawnOutcome outcome = manager.spawn(name, world, pos, profile, primeKit);
        if (!outcome.ok()) {
            return SpawnResult.failure("Could not spawn " + name + ": " + outcome.detail());
        }

        UUID id = outcome.bot().getId();
        outcome.bot().setFocusTargetName(player.getName().getString());
        KitDefinition practiceKit = PracticeContent.kit(practiceKitId);
        if (practiceKit != null) {
            KitApplier.apply(outcome.bot().getEntity(), practiceKit);
        }
        return new SpawnResult(true, List.of(id), "");
    }

    /** All-or-nothing spawn of a full match roster. */
    public static SpawnResult spawnBots(MinecraftServer server, ServerWorld world,
                                        ServerPlayerEntity player, int count,
                                        String practiceKitId) {
        List<UUID> spawned = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double[] pos = ArenaManager.botSpawn(i, count);
            SpawnResult one = spawnBot(server, world, player, "PVPBot" + (i + 1),
                    new Vec3d(pos[0], pos[1], pos[2]), practiceKitId);
            if (!one.ok()) {
                remove(server, spawned);
                return one;
            }
            spawned.addAll(one.botIds());
        }
        return new SpawnResult(true, spawned, "");
    }

    /** True once a bot has died or been removed, never for a live one. */
    public static boolean isDefeated(MinecraftServer server, UUID id) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager == null) {
            return true;
        }
        PrimeBotPlayerEntity bot = manager.byId(id).orElse(null);
        if (bot == null) {
            return true;
        }
        BotLifecycle lifecycle = bot.getLifecycle();
        return lifecycle == BotLifecycle.DEAD || lifecycle == BotLifecycle.DESTROYED;
    }

    public static void pause(MinecraftServer server, Collection<UUID> ids) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager != null) manager.pauseAll(ids);
    }

    public static void resume(MinecraftServer server, Collection<UUID> ids) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager != null) manager.resumeAll(ids);
    }

    public static void remove(MinecraftServer server, Collection<UUID> ids) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager == null) return;
        for (UUID id : new ArrayList<>(ids)) {
            manager.setPaused(id, false);
            manager.remove(id);
        }
    }

    public static boolean respawnsEnabled(MinecraftServer server) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        return manager == null || manager.respawnsEnabled();
    }

    public static void setRespawnsEnabled(MinecraftServer server, boolean enabled) {
        PrimeBotManager manager = PrimeBot.getManager(server);
        if (manager != null) manager.setRespawnBots(enabled);
    }
}
