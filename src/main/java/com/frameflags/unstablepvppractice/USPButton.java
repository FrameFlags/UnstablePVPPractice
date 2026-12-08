package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Custom-styled button replacing vanilla ButtonWidget look. */
@Environment(EnvType.CLIENT)
public class USPButton extends ButtonWidget {
    private final int accentColor;

    public USPButton(int x, int y, int width, int height, Text message, PressAction onPress, int accentColor) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION_SUPPLIER);
        this.accentColor = accentColor;
    }

    public static USPButton primary(int x, int y, int width, int height, Text message, PressAction onPress) {
        return new USPButton(x, y, width, height, message, onPress, 0xFF3AAFA9);
    }

    public static USPButton secondary(int x, int y, int width, int height, Text message, PressAction onPress) {
        return new USPButton(x, y, width, height, message, onPress, 0xFF888888);
    }

    public static USPButton danger(int x, int y, int width, int height, Text message, PressAction onPress) {
        return new USPButton(x, y, width, height, message, onPress, 0xFFCC4444);
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
        MinecraftClient client = MinecraftClient.getInstance();
        TextRenderer textRenderer = client.textRenderer;
        boolean hovered = this.isHovered();
        boolean focused = this.isFocused();
        int bg = !this.active ? 0xCC1A1A1A : (hovered || focused ? 0xEE2A2A2A : 0xCC222222);
        int border = !this.active ? 0xFF555555 : (hovered || focused ? accentColor : dim(accentColor));
        int textColor = !this.active ? 0xFF888888 : 0xFFFFFFFF;

        // Background
        context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, bg);
        // Border
        context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + 1, border);
        context.fill(this.getX(), this.getY() + this.height - 1, this.getX() + this.width, this.getY() + this.height, border);
        context.fill(this.getX(), this.getY(), this.getX() + 1, this.getY() + this.height, border);
        context.fill(this.getX() + this.width - 1, this.getY(), this.getX() + this.width, this.getY() + this.height, border);
        // Left accent bar
        context.fill(this.getX() + 1, this.getY() + 1, this.getX() + 4, this.getY() + this.height - 1, border);

        int textX = this.getX() + (this.width - textRenderer.getWidth(this.getMessage())) / 2;
        int textY = this.getY() + (this.height - 8) / 2;
        context.drawTextWithShadow(textRenderer, this.getMessage(), textX, textY, textColor);
    }

    private static int dim(int argb) {
        int a = (argb >> 24) & 0xFF;
        int r = ((argb >> 16) & 0xFF) * 2 / 3;
        int g = ((argb >> 8) & 0xFF) * 2 / 3;
        int b = (argb & 0xFF) * 2 / 3;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
