package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

@Environment(EnvType.CLIENT)
public final class UnstablePVPPracticeClient implements net.fabricmc.api.ClientModInitializer {
    public static boolean allowWorldSelect = false;

    // Pending fight: stored when START FIGHT is clicked without a loaded world.
    public static FightType pendingFightType = null;
    public static FightMode pendingMode = null;
    public static String pendingKit = null;
    public static boolean pendingFight = false;
    public static int pendingBotCount = 10;
    public static String pendingArena = "nethpot";

    private static final KeyBinding MENU_KEY = new KeyBinding(
            "key.unstablepvppractice.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_P,
            "category.unstablepvppractice");

    @Override
    public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(MENU_KEY);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (MENU_KEY.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new FightTypeScreen());
                }
            }
        });

        // Auto-start a pending fight when the player joins a world.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (pendingFight && client.player != null && pendingFightType != null && pendingMode != null && pendingKit != null) {
                client.execute(() -> {
                    ClientPlayNetworking.send(new PracticeNetworking.StartLevelPayload(
                            pendingMode.ordinal() + 1,
                            pendingFightType.ordinal(),
                            pendingKit));
                    pendingFight = false;
                    pendingFightType = null;
                    pendingMode = null;
                    pendingKit = null;
                    client.setScreen(null);
                });
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(PracticeNetworking.WinPayload.ID,
                (payload, context) -> context.client().execute(() ->
                        context.client().setScreen(new WinScreen(payload.levelId(), payload.mapId(), payload.kitId(), payload.ticks()))));
    }
}
