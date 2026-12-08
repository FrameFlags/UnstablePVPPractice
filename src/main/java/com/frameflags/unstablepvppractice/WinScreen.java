package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

@Environment(EnvType.CLIENT)
public final class WinScreen extends Screen {
    private final int levelId; // mode ordinal+1 in new flow
    private final int mapId;   // fight type ordinal
    private final String kitId;
    private final int ticks;

    public WinScreen(int levelId, int mapId, String kitId, int ticks) {
        super(Text.literal("Victory!"));
        this.levelId = levelId;
        this.mapId = mapId;
        this.kitId = kitId;
        this.ticks = ticks;
    }

    @Override
    protected void init() {
        int center = this.width / 2;
        int y = this.height / 2 - 10;

        FightMode mode = FightMode.fromId(levelId);
        FightMode next = nextMode(mode);

        this.addDrawableChild(USPButton.primary(center - 150, y, 300, 30,
                Text.literal("Next Mode: " + next.displayName),
                button -> sendStart(next.ordinal() + 1)));

        this.addDrawableChild(new USPButton(center - 150, y + 38, 300, 30,
                Text.literal("Retry " + mode.displayName),
                button -> sendStart(levelId), 0xFFFFAA33));

        this.addDrawableChild(USPButton.secondary(center - 150, y + 76, 145, 30,
                Text.literal("Stay In Arena"),
                button -> {
                    if (this.client != null) {
                        this.client.setScreen(null);
                    }
                }));

        this.addDrawableChild(USPButton.secondary(center + 5, y + 76, 145, 30,
                Text.literal("Practice Menu"),
                button -> {
                    if (this.client != null) {
                        this.client.setScreen(new FightTypeScreen());
                    }
                }));
    }

    private static FightMode nextMode(FightMode current) {
        FightMode[] vals = FightMode.values();
        int idx = current.ordinal() + 1;
        if (idx >= vals.length) idx = 0;
        return vals[idx];
    }

    private void sendStart(int targetLevel) {
        MinecraftClient client = this.client;
        if (client == null || client.world == null) {
            return;
        }
        ClientPlayNetworking.send(new PracticeNetworking.StartLevelPayload(targetLevel, mapId, kitId));
        client.setScreen(null);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        FightType fightType = FightType.fromId(mapId);
        FightMode mode = FightMode.fromId(levelId);
        KitDefinition kit = PracticeContent.kit(kitId);

        Text titleText = Text.literal("YOU WON - " + fightType.displayName + " " + mode.displayName);
        context.drawTextWithShadow(this.textRenderer, titleText,
                this.width / 2 - this.textRenderer.getWidth(titleText) / 2, this.height / 2 - 70, 0x55FF55);

        int seconds = ticks / 20;
        String time = String.format("%02d:%02d.%02d", seconds / 60, seconds % 60, (ticks % 20) * 5);
        String kitName = kit != null ? kit.name() : kitId;
        Text sub = Text.literal("Time: " + time + "  |  Kit: " + kitName);
        context.drawTextWithShadow(this.textRenderer, sub,
                this.width / 2 - this.textRenderer.getWidth(sub) / 2, this.height / 2 - 52, 0xFFFFFF);
    }
}
