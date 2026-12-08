package com.frameflags.unstablepvppractice.primebot;

import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.command.PrimeBotCommand;
import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioService;
import com.frameflags.unstablepvppractice.primebot.tuning.SavedKitStore;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningLoader;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningReloadListener;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PrimeBot mod entrypoint.
 *
 * <p><b>Server-side logic, loadable on both sides.</b> The mod loads on a
 * client so singleplayer and LAN worlds run it inside the integrated server;
 * a dedicated server runs the same code. The client half only registers server
 * events, so a multiplayer client that happens to have the jar does nothing.
 * Vanilla clients can still join a server that runs it.
 *
 * <h2>Phase 1 — Player Simulation Foundation</h2>
 * <p>This phase provides only:
 * <ul>
 *   <li>Bot spawning as a legitimate {@code ServerPlayerEntity}</li>
 *   <li>Clean lifecycle management (spawn/remove/death)</li>
 *   <li>{@code /primebot} command tree</li>
 *   <li>Stale-entity cleanup on tick</li>
 * </ul>
 *
 * <p>NO combat AI. NO advanced movement. NO item intelligence.
 * Minecraft owns all physics — we never call {@code travel()} manually.
 */
public class PrimeBot implements ModInitializer {

    public static final String MOD_ID = "primebot";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** One manager per running server (supports integrated + dedicated). */
    private static final Map<MinecraftServer, PrimeBotManager> MANAGERS =
            new ConcurrentHashMap<>();

    /** Shared loader so {@code save_kit} can write and install a kit immediately. */
    private static volatile TuningLoader tuningLoader;

    @Override
    public void onInitialize() {
        LOGGER.info("[{}] Initializing PrimeBot — Phase 1: Player Simulation", MOD_ID);

        // ── Datapack tuning ─────────────────────────────────────────────
        // Registered before lifecycle so the first server data reload has
        // already populated the active registry by the time a bot can spawn.
        TuningLoader loader = new TuningLoader(SavedKitStore.defaultStore());
        tuningLoader = loader;
        ResourceManagerHelper.get(ResourceType.SERVER_DATA)
                .registerReloadListener(new TuningReloadListener(loader));

        // ── Server lifecycle ────────────────────────────────────────────

        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            MANAGERS.put(server, new PrimeBotManager(server));
            LOGGER.info("[{}] Manager ready ({})", MOD_ID,
                    server.isDedicated() ? "dedicated" : "integrated");
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PrimeBotManager mgr = MANAGERS.get(server);
            if (mgr != null) {
                int removed = mgr.removeAll();
                if (removed > 0) {
                    LOGGER.info("[{}] Removed {} bot(s) during shutdown", MOD_ID, removed);
                }
            }
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            MANAGERS.remove(server);
            LOGGER.info("[{}] Manager released", MOD_ID);
        });

        // ── Death → respawn ─────────────────────────────────────────────
        // Vanilla never removes a dead ServerPlayerEntity, so without this a
        // bot would sit at zero health forever; the END tick used to sweep it
        // as "removed externally". The listener only marks the bot DEAD and
        // schedules the respawn, because respawning inside the death callback
        // would re-enter the player manager mid-death.
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayerEntity player)) return;
            PrimeBotManager mgr = MANAGERS.get(player.getEntityWorld().getServer());
            if (mgr != null) {
                mgr.byId(player.getUuid()).ifPresent(mgr::handleBotDeath);
            }
        });

        // ── Tick: Actuation pass (START) & Stale cleanup (END) ─────────

        // Installed before the manager's tick listener so a human snapshot is
        // taken before the bot passes run; both are written at END_SERVER_TICK.
        RecordingService.install();

        // START_SERVER_TICK: perception, decision, defense, combat, navigation and
        // actuation run before worlds and entities tick; tickAll owns the order
        // and records each pass into the manager's tick budget.
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            PrimeBotManager mgr = MANAGERS.get(server);
            if (mgr != null) {
                mgr.tickAll(server.getTicks());
            }
        });

        // END_SERVER_TICK: Cleanup pass after physics and world update
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            PrimeBotManager mgr = MANAGERS.get(server);
            if (mgr != null) {
                mgr.tick();
            }
        });

        // ── Scenario simulation ─────────────────────────────────────────
        // One permanent listener pair; a scenario run is a nullable runner
        // behind them, so running ten scenarios never leaks ten listeners.
        ScenarioService.install();

        // ── Commands ────────────────────────────────────────────────────

        CommandRegistrationCallback.EVENT.register(PrimeBotCommand::register);

        LOGGER.info("[{}] Initialization complete", MOD_ID);
    }

    /**
     * Returns the bot manager for the given server, or {@code null} if none.
     */
    public static PrimeBotManager getManager(MinecraftServer server) {
        return server == null ? null : MANAGERS.get(server);
    }

    /** Shared tuning loader, or {@code null} before the mod initialises. */
    public static TuningLoader getTuningLoader() {
        return tuningLoader;
    }

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }
}
