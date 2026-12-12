package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

@Environment(EnvType.CLIENT)
public final class UnstablePVPPracticeClient implements net.fabricmc.api.ClientModInitializer {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("uvpp");
    /** Set by the "Vanilla Worlds" escape hatch so the mixin lets SelectWorldScreen open. */
    public static boolean allowWorldSelect = false;

    // Pending match: stored when Start Match is clicked without a loaded world.
    public static String pendingArenaId = null;
    public static String pendingKitId = "elytra_mace";
    public static int pendingBots = PracticeSession.DEFAULT_BOTS;
    public static String pendingDifficulty = "apex";
    /**
     * The defeat screen to show instead of vanilla's death screen. Kept while
     * either screen is on display so the order in which the payload and the
     * death arrive never matters.
     */
    public static DefeatScreen pendingDefeatScreen;
    /** Ticks spent at the title screen since the old world unloaded. */
    private static int unloadedTicks;
    private static int waitedTicks;
    private static int pendingDisconnectTicks;
    public static boolean pendingStart = false;

    /** Last arena the player picked, so the level list re-opens on it. */
    public static String selectedArena = null;

    /** Arena world to open after the current world has been left. */
    public static String pendingWorldLoad = null;

    /** Latest server-owned match state; the P menu renders from this. */
    public static PracticeNetworking.StatusPayload status = null;

    private static final KeyBinding MENU_KEY = new KeyBinding(
            "key.unstablepvppractice.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_P,
            "category.unstablepvppractice");

    @Override
    public void onInitializeClient() {
        ClientPrefs.load();
        AdaptiveTuningStore.load();
        KeyBindingHelper.registerKeyBinding(MENU_KEY);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (MENU_KEY.wasPressed()) {
                if (client.currentScreen == null) {
                    if (client.world != null && status != null && status.active()) {
                        client.setScreen(new PracticeMenuScreen());
                    } else {
                        client.setScreen(new PlayLevelsScreen());
                    }
                }
            }

            // The practice defeat screen replaces vanilla's respawn/title
            // screen; pending stays while the defeat screen is open so a late
            // death screen is still replaced.
            var current = client.currentScreen;
            if (current instanceof DeathScreen && pendingDefeatScreen != null) {
                client.setScreen(pendingDefeatScreen);
            } else if (!(current instanceof DefeatScreen)) {
                pendingDefeatScreen = null;
            }

            // Restart: disconnect only after the stop has been processed.
            if (pendingDisconnectTicks > 0 && --pendingDisconnectTicks == 0) {
                client.execute(client::disconnect);
            }

            // Finish a map switch once the old world AND its integrated
            // server are fully gone. Deleting the save while the server is
            // still flushing it silently resurrects the old round (or leaves
            // a half-deleted world), so the wait is on the server, not ticks.
            if (pendingWorldLoad != null) {
                if (client.world != null || client.getServer() != null) {
                    unloadedTicks = 0;
                    waitedTicks++;
                    if (waitedTicks > 600) {
                        LOGGER.warn("[UVPP] World unload taking too long - renewing anyway");
                        waitedTicks = 0;
                        renewPendingWorld(client);
                    }
                } else if (++unloadedTicks > 5) {
                    waitedTicks = 0;
                    renewPendingWorld(client);
                }
                if (waitedTicks == 200 && client.currentScreen == null) {
                    // Ten seconds without a screen or a world: never leave the
                    // player on a black void.
                    LOGGER.warn("[UVPP] Restart stalled - falling back to the title screen");
                    client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
                }
            }

            tickSelfTest(client);

            // Black-screen watchdog: no world, no server and no screen can
            // only ever be an unrecoverable black void - hand back the title.
            if (client.world == null && client.getServer() == null
                    && client.currentScreen == null) {
                LOGGER.warn("[UVPP] Recovered from a black screen (no world, no screen)");
                client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
            }
        });

        // Auto-start a pending match once the practice world finishes loading.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (pendingStart && pendingArenaId != null && pendingKitId != null && client.player != null) {
                client.execute(() -> {
                    ClientPlayNetworking.send(new PracticeNetworking.StartMatchPayload(
                            pendingArenaId, pendingKitId, pendingBots, pendingDifficulty));
                    pendingStart = false;
                    client.setScreen(null);
                });
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(PracticeNetworking.DefeatPayload.ID,
                (payload, context) -> context.client().execute(() -> {
                    pendingDefeatScreen = new DefeatScreen(
                            payload.arenaId(), payload.kitId(), payload.ticks(), pendingBots);
                    context.client().setScreen(pendingDefeatScreen);
                }));

        ClientPlayNetworking.registerGlobalReceiver(PracticeNetworking.StatusPayload.ID,
                (payload, context) -> context.client().execute(() -> {
                    PracticeNetworking.StatusPayload previous = status;
                    status = payload;
                    // Text refreshes every frame from the static field; only a
                    // state transition needs the buttons rebuilt.
                    boolean changed = previous == null
                            || previous.active() != payload.active()
                            || previous.paused() != payload.paused();
                    if (changed && context.client().currentScreen instanceof PracticeMenuScreen) {
                        context.client().setScreen(new PracticeMenuScreen());
                    }
                }));
    }

    /**
     * Full match restart: leaves the current world, lets the tick pump delete
     * and re-extract the arena world, rejoins it and auto-starts the same
     * match. Blocks, entities and items all come back fresh.
     */
    public static void restartWorld(String arenaId, String kitId, int bots, String difficulty) {
        if (arenaId == null || kitId == null) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        pendingArenaId = arenaId;
        pendingKitId = kitId;
        pendingBots = Math.max(1, bots);
        if (difficulty != null) {
            pendingDifficulty = difficulty;
        }
        pendingStart = true;
        if (client.world != null && client.player != null) {
            // Stop the running match first: a bare disconnect saves it as a
            // paused session, which is then restored on the next join - the
            // "spawned into the last round" bug.
            ClientPlayNetworking.send(new PracticeNetworking.StopMatchPayload());
            status = null;
            pendingWorldLoad = arenaId;
            // Show the title screen BEFORE leaving: whatever the disconnect
            // does, the last frame can never be a black void.
            client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
            // Give the server time to process the stop (bot teardown is heavy)
            // before the disconnect, and never disconnect inline from a tick
            // or button handler - the shutdown can deadlock the caller.
            pendingDisconnectTicks = 20;
            return;
        }
        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);
        if (arena != null) {
            WorldTemplateManager.resetArenaWorld(arena);
            if (WorldTemplateManager.ensureArenaWorld(arena)) {
                WorldTemplateManager.loadArenaWorld(arena);
            }
        }
    }

    /** Deletes, re-extracts and loads the pending arena world, once. */
    private static void renewPendingWorld(MinecraftClient client) {
        String id = pendingWorldLoad;
        pendingWorldLoad = null;
        ContentData.ArenaDef arena = PracticeContent.arena(id);
        if (arena == null) {
            return;
        }
        // A failure here must never leave the player on a black screen:
        // log it, drop the pending start, show the title screen.
        try {
            WorldTemplateManager.resetArenaWorld(arena);
            if (!WorldTemplateManager.ensureArenaWorld(arena)) {
                LOGGER.warn("[UVPP] Could not prepare arena world {}", id);
                pendingStart = false;
                client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
            } else {
                WorldTemplateManager.loadArenaWorld(arena);
            }
        } catch (RuntimeException e) {
            LOGGER.error("[UVPP] Restart of arena world {} failed", id, e);
            pendingStart = false;
            client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
        }
    }

    // ── Headless self-test (CI only) ────────────────────────────────────
    // Enabled with -Duvpp.selftest.restart=true: opens the first arena,
    // issues the same restart the Restart button does, and logs PASS once
    // the renewed world has been joined again. Never active in normal play.

    private static final boolean SELFTEST_RESTART = Boolean.getBoolean("uvpp.selftest.restart");
    /** 0 open world, 1 first join, 2 restart issued, 3 wait rejoin, 4 done. */
    private static int selftestStage;
    private static int selftestTicks;

    private static void tickSelfTest(MinecraftClient client) {
        if (!SELFTEST_RESTART || selftestStage >= 4) {
            return;
        }
        selftestTicks++;
        switch (selftestStage) {
            case 0 -> {
                if (selftestTicks > 60 && !PracticeContent.arenas().isEmpty()) {
                    String id = PracticeContent.arenas().iterator().next().id;
                    LOGGER.info("[UVPP] SELFTEST: opening arena {}", id);
                    restartWorld(id, "elytra_mace", 2, pendingDifficulty);
                    pendingStart = false;
                    selftestStage = 1;
                    selftestTicks = 0;
                }
            }
            case 1 -> {
                if (client.world != null && client.player != null) {
                    if (selftestTicks > 40 && !PracticeContent.arenas().isEmpty()) {
                        String id = PracticeContent.arenas().iterator().next().id;
                        LOGGER.info("[UVPP] SELFTEST: issuing restart");
                        restartWorld(id, "elytra_mace", 2, pendingDifficulty);
                        pendingStart = false;
                        selftestStage = 2;
                        armSelftestWatchdog();
                        selftestTicks = 0;
                    }
                } else {
                    selftestTicks = 0;
                }
            }
            case 2 -> {
                if (client.world == null && client.getServer() == null) {
                    selftestStage = 3;
                    selftestTicks = 0;
                }
            }
            case 3 -> {
                if (client.world != null && client.player != null && selftestTicks > 20) {
                    LOGGER.info("[UVPP] SELFTEST: PASS restart rejoined");
                    selftestStage = 4;
                }
            }
            default -> {
            }
        }
        if (selftestTicks > 2400 && selftestStage < 4) {
            LOGGER.error("[UVPP] SELFTEST: FAIL timeout at stage {}", selftestStage);
            selftestStage = 4;
        }
    }

    /**
     * Diagnostic fuse for the self-test: if the restart has not completed
     * after 90 s, dump every thread's stack into the log and halt the JVM.
     * A blocked render thread cannot run this, hence a separate daemon.
     */
    private static void armSelftestWatchdog() {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(90_000L);
            } catch (InterruptedException interrupted) {
                return;
            }
            if (selftestStage >= 4) {
                return;
            }
            StringBuilder dump = new StringBuilder("[UVPP] SELFTEST: restart stuck - thread dump\n");
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                dump.append('"').append(thread.getName()).append("\" state=")
                        .append(thread.getState()).append('\n');
                for (StackTraceElement frame : stack) {
                    dump.append("    at ").append(frame).append('\n');
                }
            });
            LOGGER.error(dump.toString());
            Runtime.getRuntime().halt(0);
        }, "uvpp-selftest-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }
}
