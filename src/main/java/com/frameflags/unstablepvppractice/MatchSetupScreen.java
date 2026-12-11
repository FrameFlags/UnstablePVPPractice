package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Second step: how many bots to fight and which kit to use. */
@Environment(EnvType.CLIENT)
public final class MatchSetupScreen extends Screen {
    private final String arenaId;
    private final List<KitDefinition> kitList = new ArrayList<>();
    private int kitIndex;
    private int difficultyIndex;
    private TextFieldWidget botField;

    public MatchSetupScreen(String arenaId) {
        super(Text.literal("Match Setup"));
        this.arenaId = arenaId;
    }

    @Override
    protected void init() {
        kitList.clear();
        kitList.addAll(PracticeContent.kits());
        kitList.sort(Comparator.comparing(KitDefinition::id));
        if (kitList.isEmpty()) {
            kitIndex = -1;
        } else {
            kitIndex = Math.max(0, Math.min(kitIndex, kitList.size() - 1));
            String previous = UnstablePVPPracticeClient.pendingKitId;
            if (previous != null) {
                for (int i = 0; i < kitList.size(); i++) {
                    if (kitList.get(i).id().equals(previous)) {
                        kitIndex = i;
                        break;
                    }
                }
            }
        }

        int centerX = this.width / 2;
        int rowY = this.height / 2 - 20;

        this.botField = new TextFieldWidget(this.textRenderer,
                centerX - 24, rowY, 48, 20, Text.literal("Bots"));
        this.botField.setMaxLength(2);
        this.botField.setTextPredicate(text -> text.matches("\\d{0,2}"));
        this.botField.setText(String.valueOf(UnstablePVPPracticeClient.pendingBots));
        this.addDrawableChild(this.botField);

        this.addDrawableChild(USPButton.secondary(centerX - 60, rowY, 30, 20,
                Text.literal("-"), button -> adjustBots(-1)));
        this.addDrawableChild(USPButton.secondary(centerX + 30, rowY, 30, 20,
                Text.literal("+"), button -> adjustBots(1)));

        int kitY = rowY + 46;
        this.addDrawableChild(USPButton.secondary(centerX - 130, kitY, 24, 20,
                Text.literal("<"), button -> cycleKit(-1)));
        this.addDrawableChild(USPButton.secondary(centerX + 106, kitY, 24, 20,
                Text.literal(">"), button -> cycleKit(1)));

        difficultyIndex = Math.max(0,
                PracticeContent.DIFFICULTIES.indexOf(UnstablePVPPracticeClient.pendingDifficulty));
        int difficultyY = kitY + 26;
        this.addDrawableChild(USPButton.secondary(centerX - 130, difficultyY, 24, 20,
                Text.literal("<"), button -> cycleDifficulty(-1)));
        this.addDrawableChild(USPButton.secondary(centerX + 106, difficultyY, 24, 20,
                Text.literal(">"), button -> cycleDifficulty(1)));

        int bottom = this.height - 56;
        this.addDrawableChild(USPButton.primary(centerX - 110, bottom, 220, 26,
                Text.literal("Start Match"), button -> startMatch()));
        this.addDrawableChild(USPButton.secondary(centerX - 110, bottom + 30, 220, 20,
                Text.literal("Back"), button -> {
                    if (this.client != null) {
                        this.client.setScreen(new PlayLevelsScreen());
                    }
                }));
    }

    private void adjustBots(int delta) {
        int value = parseBots() + delta;
        value = Math.max(1, Math.min(PracticeSession.MAX_BOTS, value));
        this.botField.setText(String.valueOf(value));
    }

    private int parseBots() {
        try {
            return Math.max(1, Math.min(PracticeSession.MAX_BOTS,
                    Integer.parseInt(this.botField.getText().trim())));
        } catch (RuntimeException e) {
            return PracticeSession.DEFAULT_BOTS;
        }
    }

    private void cycleKit(int delta) {
        if (kitList.isEmpty()) {
            return;
        }
        kitIndex = Math.floorMod(kitIndex + delta, kitList.size());
    }

    private void cycleDifficulty(int delta) {
        difficultyIndex = Math.floorMod(difficultyIndex + delta,
                PracticeContent.DIFFICULTIES.size());
    }

    private void startMatch() {
        if (this.client == null || kitList.isEmpty() || kitIndex < 0) {
            return;
        }
        int bots = parseBots();
        String kitId = kitList.get(kitIndex).id();
        String difficulty = PracticeContent.DIFFICULTIES.get(difficultyIndex);
        UnstablePVPPracticeClient.pendingArenaId = arenaId;
        UnstablePVPPracticeClient.pendingKitId = kitId;
        UnstablePVPPracticeClient.pendingBots = bots;
        UnstablePVPPracticeClient.pendingDifficulty = difficulty;
        ClientPrefs.save(kitId, bots, difficulty);

        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);
        if (arena == null) {
            return;
        }

        if (this.client.world != null && this.client.player != null) {
            if (!this.client.isInSingleplayer()) {
                this.client.inGameHud.getChatHud().addMessage(
                        Text.literal("[Unstable PVP Practice] Matches run in singleplayer worlds."));
            } else if (WorldTemplateManager.isCurrentWorld(this.client, arena)) {
                // Restart: close this world first, then reload a renewed one
                // and auto-start there - never start in the used world.
                UnstablePVPPracticeClient.pendingStart = true;
                UnstablePVPPracticeClient.pendingWorldLoad = arenaId;
                this.client.disconnect();
            } else {
                // Different map: leave this world and auto-start once the
                // selected arena's world has loaded.
                UnstablePVPPracticeClient.pendingStart = true;
                UnstablePVPPracticeClient.pendingWorldLoad = arenaId;
                this.client.disconnect();
            }
            return;
        }

        // No world loaded: open the arena's bundled map, then auto-start.
        WorldTemplateManager.resetArenaWorld(arena);
        if (WorldTemplateManager.ensureArenaWorld(arena)) {
            UnstablePVPPracticeClient.pendingStart = true;
            WorldTemplateManager.loadArenaWorld(arena);
        } else {
            UnstablePVPPracticeClient.allowWorldSelect = true;
            this.client.setScreen(new SelectWorldScreen(this));
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        int centerX = this.width / 2;
        ContentData.ArenaDef arena = PracticeContent.arena(arenaId);

        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal("Match Setup"),
                centerX, 18, 0xFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Arena: " + (arena == null ? arenaId : arena.name)),
                centerX, 32, 0xFF3AAFA9);

        if (arena != null) {
            ItemStack icon = PracticeUi.icon(arena.icon);
            context.drawItem(icon, centerX - 60, 46);
        }

        context.drawTextWithShadow(this.textRenderer, Text.literal("Bots to fight (1-" + PracticeSession.MAX_BOTS + ")"),
                centerX - 130, this.height / 2 - 36, 0xAAAAAA);

        if (kitList.isEmpty()) {
            context.drawTextWithShadow(this.textRenderer, Text.literal("No kits loaded"),
                    centerX - 60, this.height / 2 + 30, 0xFF5555);
            return;
        }
        KitDefinition kit = kitList.get(kitIndex);
        int kitY = this.height / 2 + 26;
        ItemStack kitIcon = kit.entries().isEmpty()
                ? PracticeUi.icon("minecraft:barrier")
                : PracticeUi.icon(kit.entries().get(0).itemId());
        context.drawItem(kitIcon, centerX - 100, kitY);
        context.drawTextWithShadow(this.textRenderer, Text.literal(kit.name()),
                centerX - 78, kitY + 4, 0xFFFFFF);
        context.drawTextWithShadow(this.textRenderer,
                Text.literal((kitIndex + 1) + " / " + kitList.size()),
                centerX - 130, kitY + 4, 0x888888);

        int difficultyY = kitY + 26;
        context.drawTextWithShadow(this.textRenderer,
                Text.literal("Difficulty: " + PracticeContent.difficultyName(
                        PracticeContent.DIFFICULTIES.get(difficultyIndex))),
                centerX - 78, difficultyY + 4, 0xFFFFFF);
    }
}
