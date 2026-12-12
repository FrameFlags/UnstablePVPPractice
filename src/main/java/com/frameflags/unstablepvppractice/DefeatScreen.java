package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

@Environment(EnvType.CLIENT)
public final class DefeatScreen extends Screen {
    private final String arenaId;
    private final String kitId;
    private final int ticks;
    private final int bots;

    public DefeatScreen(String arenaId, String kitId, int ticks, int bots) {
        super(Text.literal("Defeat"));
        this.arenaId = arenaId;
        this.kitId = kitId;
        this.ticks = ticks;
        this.bots = bots;
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int y = this.height / 2 + 4;

        this.addDrawableChild(USPButton.primary(centerX - 110, y, 220, 26,
                Text.literal("Restart"), button -> restart()));
        this.addDrawableChild(USPButton.secondary(centerX - 110, y + 32, 220, 24,
                Text.literal("To Lobby"), button -> {
                    if (this.client != null) {
                        this.client.setScreen(new PlayLevelsScreen());
                    }
                }));
        this.addDrawableChild(USPButton.secondary(centerX - 110, y + 60, 220, 20,
                Text.literal("Back to Game"), button -> {
                    if (this.client != null) {
                        this.client.setScreen(null);
                    }
                }));
    }

    private void restart() {
        if (this.client == null) {
            return;
        }
        // A real restart: leave the world, delete and recreate it, rejoin and
        // auto-start - never start again inside the used world.
        UnstablePVPPracticeClient.restartWorld(
                arenaId, kitId, bots, UnstablePVPPracticeClient.pendingDifficulty);
        this.client.setScreen(null);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int centerX = this.width / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("YOU DIED"),
                centerX, this.height / 2 - 52, 0xFF5555);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Survived " + PracticeUi.time(ticks)
                        + "  |  Arena: " + PracticeUi.arenaName(arenaId)),
                centerX, this.height / 2 - 34, 0xAAAAAA);
    }
}
