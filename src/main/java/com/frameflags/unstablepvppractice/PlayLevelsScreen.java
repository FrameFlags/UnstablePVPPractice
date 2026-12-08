package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** "Play Levels": arena cards with an icon render, a Play button and a way back. */
@Environment(EnvType.CLIENT)
public final class PlayLevelsScreen extends Screen {
    private static final int CARD_W = 150;
    private static final int CARD_H = 68;
    private static final int GAP = 12;

    private record Card(String arenaId, int x, int y) {
    }

    private final List<Card> cards = new ArrayList<>();
    private String selectedArena;
    private ButtonWidget playButton;

    public PlayLevelsScreen() {
        super(Text.literal("Play Levels"));
    }

    @Override
    protected void init() {
        cards.clear();
        List<ContentData.ArenaDef> arenas = new ArrayList<>(PracticeContent.arenas());

        selectedArena = UnstablePVPPracticeClient.selectedArena;
        if (selectedArena == null || PracticeContent.arena(selectedArena) == null) {
            selectedArena = arenas.isEmpty() ? null : arenas.get(0).id;
        }

        int cols = Math.min(3, Math.max(1, arenas.size()));
        int rows = (arenas.size() + cols - 1) / cols;
        int gridW = cols * CARD_W + (cols - 1) * GAP;
        int gridH = rows * CARD_H + (rows - 1) * GAP;
        int startX = (this.width - gridW) / 2;
        int startY = Math.max(52, (this.height - gridH) / 2 - 18);

        for (int i = 0; i < arenas.size(); i++) {
            int col = i % cols;
            int row = i / cols;
            cards.add(new Card(arenas.get(i).id,
                    startX + col * (CARD_W + GAP), startY + row * (CARD_H + GAP)));
        }

        int bottom = Math.min(this.height - 30, startY + gridH + 16);
        playButton = this.addDrawableChild(USPButton.primary(
                this.width / 2 - 160, bottom, 100, 24, Text.literal("Play"),
                button -> openSetup()));
        playButton.active = selectedArena != null;
        this.addDrawableChild(USPButton.secondary(
                this.width / 2 - 52, bottom, 100, 24, Text.literal("Back"),
                button -> back()));
        this.addDrawableChild(USPButton.secondary(
                this.width / 2 + 56, bottom, 104, 24, Text.literal("Vanilla Worlds"),
                button -> {
                    UnstablePVPPracticeClient.allowWorldSelect = true;
                    if (this.client != null) {
                        this.client.setScreen(new SelectWorldScreen(this));
                    }
                }));
    }

    private void openSetup() {
        if (selectedArena == null || this.client == null) {
            return;
        }
        UnstablePVPPracticeClient.selectedArena = selectedArena;
        this.client.setScreen(new MatchSetupScreen(selectedArena));
    }

    private void back() {
        if (this.client != null) {
            this.client.setScreen(new TitleScreen());
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (Card card : cards) {
                if (mouseX >= card.x() && mouseX < card.x() + CARD_W
                        && mouseY >= card.y() && mouseY < card.y() + CARD_H) {
                    selectedArena = card.arenaId();
                    if (playButton != null) {
                        playButton.active = true;
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Play Levels"),
                this.width / 2, 18, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Choose an arena, then press Play"), this.width / 2, 32, 0xAAAAAA);

        for (Card card : cards) {
            renderCard(context, card, mouseX, mouseY);
        }
    }

    private void renderCard(DrawContext context, Card card, int mouseX, int mouseY) {
        ContentData.ArenaDef arena = PracticeContent.arena(card.arenaId());
        if (arena == null) {
            return;
        }
        boolean hovered = mouseX >= card.x() && mouseX < card.x() + CARD_W
                && mouseY >= card.y() && mouseY < card.y() + CARD_H;
        boolean selected = card.arenaId().equals(selectedArena);

        int bg = selected ? 0xEE1E3B37 : hovered ? 0xEE2A2A2A : 0xCC222222;
        int border = selected ? 0xFF3AAFA9 : hovered ? 0xFF9A9A9A : 0xFF555555;
        context.fill(card.x(), card.y(), card.x() + CARD_W, card.y() + CARD_H, bg);
        PracticeUi.border(context, card.x(), card.y(), CARD_W, CARD_H, border);
        if (selected) {
            context.fill(card.x() + 1, card.y() + 1, card.x() + 5, card.y() + CARD_H - 1, border);
        }

        ItemStack icon = PracticeUi.icon(arena.icon);
        context.drawItem(icon, card.x() + 8, card.y() + 8);

        context.drawTextWithShadow(this.textRenderer, Text.literal(arena.name),
                card.x() + 30, card.y() + 10, 0xFFFFFF);
        PracticeUi.drawWrapped(context, this.textRenderer, arena.description,
                card.x() + 8, card.y() + 30, CARD_W - 16, 0xAAAAAA);

        if (selected) {
            context.drawTextWithShadow(this.textRenderer, Text.literal("SELECTED"),
                    card.x() + 8, card.y() + CARD_H - 14, 0xFF3AAFA9);
        }
    }
}
