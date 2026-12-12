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

            // Finish a map switch once the old world has fully unloaded.
            if (pendingWorldLoad != null) {
                if (client.world != null) {
                    unloadedTicks = 0;
                } else if (++unloadedTicks > 5) {
                    // A few ticks of grace after the world unloads so the
                    // integrated server finishes flushing its save before the
                    // files are renewed; kept pending until the load starts.
                    String id = pendingWorldLoad;
                    pendingWorldLoad = null;
                    ContentData.ArenaDef arena = PracticeContent.arena(id);
                    if (arena == null) {
                        return;
                    }
                    // A failure here must never leave the player on a black
                    // screen: log it, drop the pending start, show the title.
                    try {
                        WorldTemplateManager.resetArenaWorld(arena);
                        if (!WorldTemplateManager.ensureArenaWorld(arena)) {
                            LOGGER.warn("[UVPP] Could not prepare arena world {}", id);
                        } else {
                            WorldTemplateManager.loadArenaWorld(arena);
                        }
                    } catch (RuntimeException e) {
                        LOGGER.error("[UVPP] Restart of arena world {} failed", id, e);
                        pendingStart = false;
                        client.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
                    }
                }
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
            pendingWorldLoad = arenaId;
            client.disconnect();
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
}
