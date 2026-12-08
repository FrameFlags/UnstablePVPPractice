package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.List;
import java.util.Objects;

/**
 * The recorder's view of one player at the moment the tick's action was
 * chosen.
 *
 * <p>Positions are absolute; velocity is the engine's value for the player.
 * {@code heldItem}, {@code offHandItem}, {@code hotbar} and {@code armor} are
 * registry ids such as {@code minecraft:diamond_sword}. They are dataset
 * metadata, not a capability check; no decision path may branch on them.
 *
 * <p>{@code hotbarEnchantments} parallels {@code hotbar}: two maces share one
 * item id and are still different tactics, so the id alone cannot tell a Wind
 * Burst swap from a Breach swap. Empty string means no enchantments.
 *
 * <p>{@code hotbar} is slots 0-8 in order, {@code armor} is helmet, chest,
 * leggings, boots, and empty slots read {@code minecraft:air}. {@code airTicks}
 * counts consecutive observed ticks off the ground, because server-side
 * players never accumulate vanilla {@code fallDistance}; a falling critical
 * has to be learnable from a value that is real for humans too.
 *
 * <p>{@code handSwinging} and {@code gliding} are engine state, not action
 * labels. VexBot drives its fake players by direct method calls, so its input
 * never reaches Fabric's callbacks; the recorder derives its swing and elytra
 * actions from these fields changing between consecutive snapshots.
 */
public record SelfState(
        float health,
        int food,
        double x,
        double y,
        double z,
        double velocityX,
        double velocityY,
        double velocityZ,
        float yaw,
        float pitch,
        boolean onGround,
        boolean sprinting,
        boolean sneaking,
        boolean usingItem,
        int itemUseTicks,
        boolean handSwinging,
        boolean gliding,
        float attackCooldown,
        String heldItem,
        int selectedSlot,
        float absorption,
        int airTicks,
        String offHandItem,
        List<String> hotbar,
        List<String> hotbarEnchantments,
        List<String> armor,
        List<EffectState> effects) {

    public static final int HOTBAR_SIZE = 9;
    public static final int ARMOR_SIZE = 4;

    public SelfState {
        Objects.requireNonNull(heldItem, "heldItem");
        Objects.requireNonNull(offHandItem, "offHandItem");
        Objects.requireNonNull(hotbar, "hotbar");
        Objects.requireNonNull(hotbarEnchantments, "hotbarEnchantments");
        Objects.requireNonNull(armor, "armor");
        Objects.requireNonNull(effects, "effects");
        if (selectedSlot < 0 || selectedSlot > 8) {
            throw new IllegalArgumentException(
                    "selectedSlot must be 0..8, got " + selectedSlot);
        }
        if (itemUseTicks < 0) {
            throw new IllegalArgumentException(
                    "itemUseTicks must be non-negative, got " + itemUseTicks);
        }
        if (absorption < 0.0f) {
            throw new IllegalArgumentException(
                    "absorption must be non-negative, got " + absorption);
        }
        if (airTicks < 0) {
            throw new IllegalArgumentException(
                    "airTicks must be non-negative, got " + airTicks);
        }
        if (hotbar.size() != HOTBAR_SIZE) {
            throw new IllegalArgumentException(
                    "hotbar must hold " + HOTBAR_SIZE + " slots, got " + hotbar.size());
        }
        if (hotbarEnchantments.size() != HOTBAR_SIZE) {
            throw new IllegalArgumentException("hotbarEnchantments must hold " + HOTBAR_SIZE
                    + " slots, got " + hotbarEnchantments.size());
        }
        if (armor.size() != ARMOR_SIZE) {
            throw new IllegalArgumentException(
                    "armor must hold " + ARMOR_SIZE + " slots, got " + armor.size());
        }
        for (String item : hotbar) {
            Objects.requireNonNull(item, "hotbar item");
        }
        for (String fingerprint : hotbarEnchantments) {
            Objects.requireNonNull(fingerprint, "hotbar enchantment");
        }
        for (String item : armor) {
            Objects.requireNonNull(item, "armor item");
        }
        for (EffectState effect : effects) {
            Objects.requireNonNull(effect, "effect");
        }
        hotbar = List.copyOf(hotbar);
        hotbarEnchantments = List.copyOf(hotbarEnchantments);
        armor = List.copyOf(armor);
        effects = List.copyOf(effects);
    }
}
