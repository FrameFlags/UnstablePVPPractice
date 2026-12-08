package com.frameflags.unstablepvppractice;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

@Environment(EnvType.CLIENT)
public final class ConfigScreen extends Screen {
    private final FightType fightType;
    private int botCount = 10;
    private TextFieldWidget botCountField;
    private String selectedArena = "nethpot";
    private String status = "Configure your battle.";
    private boolean arenaDropdownOpen = false;

    private static final List<String> ARENAS = new ArrayList<>();
    static {
        ARENAS.add("nethpot");
        ARENAS.add("forest");
        ARENAS.add("desert");
        ARENAS.add("nether");
        ARENAS.add("snow");
    }

    public ConfigScreen(FightType fightType) {
        super(Text.literal("Unstable PVP Practice - Configure"));
        this.fightType = fightType;
    }

    @Override
    protected void init() {
        int listWidth = 360;
        int listX = (this.width - listWidth) / 2;
        int y = 50;

        // Header
        this.addDrawableChild(USPButton.secondary(listX, y, listWidth, 20,
                Text.literal("Fight: " + fightType.displayName), button -> {}));
        y += 30;

        // Bot count label
        this.addDrawableChild(USPButton.secondary(listX, y, listWidth, 16,
                Text.literal("Bot Count:"), button -> {}));
        y += 20;

        // Bot count text field
        botCountField = new TextFieldWidget(this.textRenderer, listX + 10, y, listWidth - 20, 20, Text.literal("Bot Count"));
        botCountField.setText(String.valueOf(botCount));
        botCountField.setChangedListener(text -> {
            try {
                int v = Integer.parseInt(text.trim());
                if (v >= 1 && v <= 1000) botCount = v;
            } catch (NumberFormatException ignored) {}
        });
        this.addDrawableChild(botCountField);
        y += 28;

        // Up/Down buttons for bot count
        this.addDrawableChild(USPButton.secondary(listX + 10, y, 40, 20,
                Text.literal("▲"), button -> {
                    botCount = Math.min(1000, botCount + 1);
                    botCountField.setText(String.valueOf(botCount));
                }));
        this.addDrawableChild(USPButton.secondary(listX + 60, y, 40, 20,
                Text.literal("▼"), button -> {
                    botCount = Math.max(1, botCount - 1);
                    botCountField.setText(String.valueOf(botCount));
                }));
        y += 30;

        // Arena selection label
        this.addDrawableChild(USPButton.secondary(listX, y, listWidth, 16,
                Text.literal("Arena:"), button -> {}));
        y += 20;

        // Arena selection button (opens dropdown)
        this.addDrawableChild(new USPButton(listX + 10, y, listWidth - 20, 24,
                Text.literal(selectedArena),
                button -> {
                    arenaDropdownOpen = !arenaDropdownOpen;
                }, 0xFF55AAFF));
        y += 32;

        // Arena dropdown options (shown when open)
        if (arenaDropdownOpen) {
            int optionY = y;
            for (String arena : ARENAS) {
                final String a = arena;
                this.addDrawableChild(new USPButton(listX + 10, optionY, listWidth - 20, 22,
                        Text.literal(arena),
                        button -> {
                            selectedArena = a;
                            arenaDropdownOpen = false;
                            status = "Arena: " + a;
                        }, 0xFF888888));
                optionY += 24;
            }
            y = optionY + 8;
        }

        // Play button
        this.addDrawableChild(USPButton.primary(listX, y, listWidth, 34,
                Text.literal("PLAY"),
                button -> startFight()));

        y += 42;

        // Back button
        this.addDrawableChild(USPButton.secondary(listX, y, listWidth / 2 - 4, 24,
                Text.literal("Back"),
                button -> {
                    if (this.client != null) {
                        this.client.setScreen(new FightTypeScreen());
                    }
                }));

        // Vanilla Worlds button
        this.addDrawableChild(USPButton.secondary(listX + listWidth / 2 + 4, y, listWidth / 2 - 4, 24,
                Text.literal("Vanilla Worlds"),
                button -> {
                    MinecraftClient client = this.client;
                    if (client != null) {
                        UnstablePVPPracticeClient.allowWorldSelect = true;
                        client.setScreen(new SelectWorldScreen(this));
                    }
                }));
    }

    private void startFight() {
        MinecraftClient client = this.client;
        if (client == null) return;

        UnstablePVPPracticeClient.pendingFightType = FightType.NETH_POT;
        UnstablePVPPracticeClient.pendingMode = FightMode.ONE_V_ONE;
        UnstablePVPPracticeClient.pendingKit = "nethpot";
        UnstablePVPPracticeClient.pendingFight = true;
        UnstablePVPPracticeClient.pendingBotCount = botCount;
        UnstablePVPPracticeClient.pendingArena = selectedArena;

        if (client.world != null) {
            ClientPlayNetworking.send(new PracticeNetworking.StartLevelPayload(
                    1, FightType.NETH_POT.ordinal(), "nethpot"));
            UnstablePVPPracticeClient.pendingFight = false;
            client.setScreen(null);
        } else {
            status = "Loading fight world...";
            new Thread(() -> {
                boolean ok = WorldTemplateManager.ensureFightWorld(FightType.NETH_POT);
                if (client != null) {
                    client.execute(() -> {
                        if (ok) {
                            WorldTemplateManager.loadFightWorld(FightType.NETH_POT);
                        } else {
                            UnstablePVPPracticeClient.allowWorldSelect = true;
                            client.setScreen(new SelectWorldScreen(this));
                            status = "No bundled world for NethPot";
                        }
                    });
                }
            }, "usp-world-loader").start();
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(this.textRenderer, this.title,
                this.width / 2 - this.textRenderer.getWidth(this.title) / 2, 18, 0xFFFFFF);

        context.drawTextWithShadow(this.textRenderer, Text.literal(status),
                this.width / 2 - this.textRenderer.getWidth(status) / 2, this.height - 24, 0xFFDD55);
    }
}
