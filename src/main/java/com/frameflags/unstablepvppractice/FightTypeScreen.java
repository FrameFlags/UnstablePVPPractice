package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.text.Text;

@Environment(EnvType.CLIENT)
public final class FightTypeScreen extends Screen {
    private FightType selected = FightType.NETH_POT;
    private String status = "Select a fight type.";

    public FightTypeScreen() {
        super(Text.literal("Unstable PVP Practice - Select Fight"));
    }

    @Override
    protected void init() {
        int listWidth = 340;
        int listX = (this.width - listWidth) / 2;
        int startY = 44;
        int rowHeight = 30;

        int index = 0;
        for (FightType type : FightType.values()) {
            final FightType t = type;
            int y = startY + index * (rowHeight + 4);
            int[] tcolors = {0xFF55AA55, 0xFFFFAA33, 0xFFAA55FF, 0xFF55CCFF};
            int c = tcolors[index % tcolors.length];
            this.addDrawableChild(new USPButton(listX + 24, y, listWidth - 24, rowHeight,
                    Text.literal(type.displayName + "  -  " + type.description),
                    button -> {
                        selected = t;
                        status = "Selected: " + t.displayName;
                    }, c));
            index++;
        }

        int btnY = startY + FightType.values().length * (rowHeight + 4) + 8;
        this.addDrawableChild(USPButton.primary(listX, btnY, listWidth, 30,
                Text.literal("PLAY (Configure)"),
                button -> {
                    if (this.client != null) {
                        this.client.setScreen(new ConfigScreen(selected));
                    }
                }));

        this.addDrawableChild(USPButton.secondary(listX, btnY + 38, listWidth / 2 - 4, 24,
                Text.literal("Vanilla Worlds"),
                button -> {
                    MinecraftClient client = this.client;
                    if (client != null) {
                        UnstablePVPPracticeClient.allowWorldSelect = true;
                        client.setScreen(new SelectWorldScreen(this));
                    }
                }));

        this.addDrawableChild(USPButton.secondary(listX + listWidth / 2 + 4, btnY + 38, listWidth / 2 - 4, 24,
                Text.literal("Back"),
                button -> {
                    if (this.client != null) {
                        this.client.setScreen(null);
                    }
                }));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(this.textRenderer, this.title,
                this.width / 2 - this.textRenderer.getWidth(this.title) / 2, 18, 0xFFFFFF);

        int rowHeight = 30;
        int listWidth = 340;
        int listX = (this.width - listWidth) / 2;
        int startY = 40;
        int[] colors = {0x55FF55, 0xFFAA33, 0xAA55FF, 0x55CCFF};
        int index = 0;
        for (FightType type : FightType.values()) {
            int y = startY + index * (rowHeight + 4);
            context.fill(listX, y, listX + 20, y + rowHeight, 0xFF333333);
            context.fill(listX + 2, y + 2, listX + 18, y + rowHeight - 2, colors[index % colors.length] | 0xFF000000);
            String initial = type.displayName.substring(0, 1).toUpperCase();
            context.drawTextWithShadow(this.textRenderer, Text.literal(initial),
                    listX + 10 - this.textRenderer.getWidth(initial) / 2, y + 11, 0xFFFFFF);
            index++;
        }

        context.drawTextWithShadow(this.textRenderer, Text.literal(status),
                this.width / 2 - this.textRenderer.getWidth(status) / 2, this.height - 24, 0xFFDD55);
    }
}
