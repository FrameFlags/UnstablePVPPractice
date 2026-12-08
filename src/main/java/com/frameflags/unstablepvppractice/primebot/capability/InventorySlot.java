package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.entity.EquipmentSlot;

/**
 * Immutable identity of a tracked inventory slot.
 *
 * <p>Hotbar indices {@code 0..8} alias main-section indices {@code 0..8}.
 * Armor uses the canonical order feet=0, legs=1, chest=2, head=3.
 */
public record InventorySlot(Section section, int index) {

    /** Tracked inventory region. */
    public enum Section {
        MAIN,
        ARMOR,
        OFFHAND
    }

    /**
     * Main inventory slot {@code 0..35}.
     */
    public static InventorySlot main(int index) {
        return new InventorySlot(Section.MAIN, requireMainIndex(index));
    }

    /**
     * Hotbar slot {@code 0..8}, stored in the main section.
     */
    public static InventorySlot hotbar(int index) {
        if (index < 0 || index > 8) {
            throw new IllegalArgumentException("hotbar index out of range: " + index);
        }
        return new InventorySlot(Section.MAIN, index);
    }

    /**
     * Armor slot by equipment slot. Rejects non-armor slots.
     */
    public static InventorySlot armor(EquipmentSlot slot) {
        if (slot == null) {
            throw new IllegalArgumentException("armor slot must not be null");
        }
        return new InventorySlot(Section.ARMOR, armorIndex(slot));
    }

    /**
     * The single offhand slot.
     */
    public static InventorySlot offhand() {
        return new InventorySlot(Section.OFFHAND, 0);
    }

    private static int requireMainIndex(int index) {
        if (index < 0 || index > 35) {
            throw new IllegalArgumentException("main index out of range: " + index);
        }
        return index;
    }

    private static int armorIndex(EquipmentSlot slot) {
        return switch (slot) {
            case FEET -> 0;
            case LEGS -> 1;
            case CHEST -> 2;
            case HEAD -> 3;
            default -> throw new IllegalArgumentException("not an armor slot: " + slot);
        };
    }
}
