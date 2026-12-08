package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** The in-game P menu: pause, resume or stop the match without leaving the world. */
@Environment(EnvType.CLIENT)
public final class PracticeMenuScreen extends Screen {
    public PracticeMenuScreen() {
        super(Text.literal("Practice Menu"));
    }

    /**
     * The server keeps ticking while this menu is open, otherwise the pause
     * request could never be processed.
     */
    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    protected void init() {
        PracticeNetworking.StatusPayload status = UnstablePVPPracticeClient.status;
        boolean active = status != null && status.active();
        boolean paused = status != null && status.paused();
        int centerX = this.width / 2;
        int y = this.height / 2 + 8;

        if (active) {
            this.addDrawableChild(USPButton.primary(centerX - 110, y, 220, 26,
                    Text.literal(paused ? "Resume Match" : "Pause Match"),
                    button -> {
                        ClientPlayNetworking.send(new PracticeNetworking.PauseMatchPayload(!paused));
                        closeToGame();
                    }));
            this.addDrawableChild(USPButton.danger(centerX - 110, y + 32, 220, 24,
                    Text.literal("Stop Game"),
                    button -> {
                        ClientPlayNetworking.send(new PracticeNetworking.StopMatchPayload());
                        UnstablePVPPracticeClient.status = null;
                        if (this.client != null) {
                            this.client.setScreen(new PlayLevelsScreen());
                        }
                    }));
        } else {
            this.addDrawableChild(USPButton.primary(centerX - 110, y, 220, 26,
                    Text.literal("Play Levels"),
                    button -> {
                        if (this.client != null) {
                            this.client.setScreen(new PlayLevelsScreen());
                        }
                    }));
        }

        this.addDrawableChild(USPButton.secondary(centerX - 110, y + (active ? 62 : 32), 220, 20,
                Text.literal("Back to Game"), button -> closeToGame()));
    }

    private void closeToGame() {
        if (this.client != null) {
            this.client.setScreen(null);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        int centerX = this.width / 2;
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Practice Menu"),
                centerX, 18, 0xFFFFFF);

        PracticeNetworking.StatusPayload status = UnstablePVPPracticeClient.status;
        if (status == null || !status.active()) {
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.literal("No active match"), centerX, 40, 0xAAAAAA);
            return;
        }

        int y = 40;
        line(context, centerX, y, "Arena: " + PracticeUi.arenaName(status.arenaId()), 0xFF3AAFA9);
        y += 12;
        line(context, centerX, y, "Kit: " + PracticeUi.kitName(status.kitId()), 0xFFFFFF);
        y += 12;
        line(context, centerX, y, "Opponents left: " + status.alive() + " / " + status.total()
                + "   Defeated: " + status.defeated(), 0xFFFFFF);
        y += 12;
        line(context, centerX, y, "Time: " + PracticeUi.time(status.ticks()), 0xFFFFFF);
        y += 12;
        line(context, centerX, y, status.paused() ? "PAUSED" : "RUNNING",
                status.paused() ? 0xFFDDAA33 : 0xFF55FF55);
        y += 12;
        if (status.paused()) {
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.literal("Paused matches survive leaving the world."), centerX, y, 0x888888);
        }
    }

    private void line(DrawContext context, int centerX, int y, String text, int color) {
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(text), centerX, y, color);
    }
}
