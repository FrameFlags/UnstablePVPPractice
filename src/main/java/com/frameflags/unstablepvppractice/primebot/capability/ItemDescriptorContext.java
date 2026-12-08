package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.entity.EquipmentSlot;

import java.util.Objects;
import java.util.Optional;

/**
 * Slot and equipment context passed to capability providers during extraction.
 */
public record ItemDescriptorContext(InventorySlot slot, Optional<EquipmentSlot> equipmentSlot) {

    public ItemDescriptorContext {
        Objects.requireNonNull(slot, "slot");
        equipmentSlot = equipmentSlot == null ? Optional.empty() : equipmentSlot;
    }

    /**
     * Context without equipment metadata.
     */
    public static ItemDescriptorContext of(InventorySlot slot) {
        return new ItemDescriptorContext(slot, Optional.empty());
    }
}
