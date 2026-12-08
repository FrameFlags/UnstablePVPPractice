package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Small shared helpers for the practice screens. */
@Environment(EnvType.CLIENT)
public final class PracticeUi {
    private PracticeUi() {
    }

    /** Resolves a namespaced item id into a stack for icon rendering. */
    public static ItemStack icon(String id) {
        Identifier identifier = id == null ? null : Identifier.tryParse(id);
        if (identifier == null || !Registries.ITEM.containsId(identifier)) {
            return new ItemStack(Items.BARRIER);
        }
        return new ItemStack(Registries.ITEM.get(identifier));
    }

    public static void drawWrapped(DrawContext context, TextRenderer renderer, String text,
                                   int x, int y, int maxWidth, int color) {
        int lineY = y;
        for (String line : wrap(renderer, text, maxWidth)) {
            context.drawTextWithShadow(renderer, Text.literal(line), x, lineY, color);
            lineY += 10;
        }
    }

    public static List<String> wrap(TextRenderer renderer, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (renderer.getWidth(candidate) > maxWidth && current.length() > 0) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        return lines;
    }

    public static String time(int ticks) {
        int seconds = Math.max(0, ticks) / 20;
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    /** 1px border drawn as four fills (works on every 1.21.1 DrawContext). */
    public static void border(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y, x + 1, y + height, color);
        context.fill(x + width - 1, y, x + width, y + height, color);
    }

    public static String arenaName(String arenaId) {
        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);
        return arena == null ? arenaId : arena.name;
    }

    public static String kitName(String kitId) {
        KitDefinition kit = PracticeContent.kit(kitId);
        return kit == null ? kitId : kit.name();
    }
}
