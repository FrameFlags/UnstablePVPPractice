package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

@Environment(EnvType.CLIENT)
public final class WinScreen extends Screen {
    private final String arenaId;
    private final String kitId;
    private final int ticks;
    private final int bots;

    public WinScreen(String arenaId, String kitId, int ticks, int bots) {
        super(Text.literal("Victory!"));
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
                Text.literal("Play Again"), button -> retry()));
        this.addDrawableChild(USPButton.secondary(centerX - 110, y + 32, 220, 24,
                Text.literal("Play Levels"), button -> {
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

    private void retry() {
        if (this.client == null) {
            return;
        }
        if (this.client.world != null && this.client.player != null) {
            ClientPlayNetworking.send(new PracticeNetworking.StartMatchPayload(arenaId, kitId, bots));
            this.client.setScreen(null);
        } else {
            this.client.setScreen(new MatchSetupScreen(arenaId));
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int centerX = this.width / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("VICTORY"),
                centerX, this.height / 2 - 56, 0x55FF55);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Cleared " + bots + " opponent" + (bots == 1 ? "" : "s")),
                centerX, this.height / 2 - 40, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Time: " + PracticeUi.time(ticks)
                        + "  |  Arena: " + PracticeUi.arenaName(arenaId)
                        + "  |  Kit: " + PracticeUi.kitName(kitId)),
                centerX, this.height / 2 - 26, 0xAAAAAA);
    }
}
