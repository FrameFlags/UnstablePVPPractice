package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.entity.EquipmentSlot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable indexed view of a bot's tracked inventory at one revision.
 *
 * <p>All collections are defensive unmodifiable copies. The hotbar is derived
 * from main slots {@code 0..8}; armor is keyed by canonical equipment slot.
 * Capabilities are the union across every tracked descriptor.
 */
public final class InventorySnapshot {

    /** Canonical armor order: feet, legs, chest, head. */
    public static final List<EquipmentSlot> ARMOR_ORDER =
            List.of(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);

    /** Main inventory slot count (includes hotbar {@code 0..8}). */
    public static final int MAIN_SIZE = 36;

    /** Hotbar slot count. */
    public static final int HOTBAR_SIZE = 9;

    private final List<ItemDescriptor> mainInventory;
    private final Map<EquipmentSlot, ItemDescriptor> armor;
    private final ItemDescriptor offhand;
    private final int selectedHotbarSlot;
    private final Set<ItemCapability> capabilities;
    private final long revision;
    private final long sourceTick;
    private final InventoryFingerprint fingerprint;

    public InventorySnapshot(List<ItemDescriptor> mainInventory,
                             Map<EquipmentSlot, ItemDescriptor> armor,
                             ItemDescriptor offhand,
                             int selectedHotbarSlot,
                             long revision,
                             long sourceTick,
                             InventoryFingerprint fingerprint) {
        Objects.requireNonNull(mainInventory, "mainInventory");
        Objects.requireNonNull(armor, "armor");
        Objects.requireNonNull(offhand, "offhand");
        Objects.requireNonNull(fingerprint, "fingerprint");
        if (mainInventory.size() != MAIN_SIZE) {
            throw new IllegalArgumentException("main inventory must hold 36 descriptors");
        }
        if (selectedHotbarSlot < 0 || selectedHotbarSlot >= HOTBAR_SIZE) {
            throw new IllegalArgumentException("selected slot out of range: " + selectedHotbarSlot);
        }

        this.mainInventory = Collections.unmodifiableList(new ArrayList<>(mainInventory));
        Map<EquipmentSlot, ItemDescriptor> armorCopy = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : ARMOR_ORDER) {
            armorCopy.put(slot, Objects.requireNonNull(armor.get(slot), "armor " + slot));
        }
        this.armor = Collections.unmodifiableMap(armorCopy);
        this.offhand = offhand;
        this.selectedHotbarSlot = selectedHotbarSlot;
        this.revision = revision;
        this.sourceTick = sourceTick;
        this.fingerprint = fingerprint;

        EnumSet<ItemCapability> union = EnumSet.noneOf(ItemCapability.class);
        for (ItemDescriptor descriptor : this.mainInventory) {
            union.addAll(descriptor.capabilities());
        }
        for (ItemDescriptor descriptor : this.armor.values()) {
            union.addAll(descriptor.capabilities());
        }
        union.addAll(this.offhand.capabilities());
        this.capabilities = union.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(union));
    }

    /**
     * Empty pre-first-scan snapshot at revision zero.
     */
    public static InventorySnapshot empty() {
        List<ItemDescriptor> main = new ArrayList<>(MAIN_SIZE);
        for (int index = 0; index < MAIN_SIZE; index++) {
            main.add(ItemDescriptor.empty(InventorySlot.main(index)));
        }
        Map<EquipmentSlot, ItemDescriptor> armor = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : ARMOR_ORDER) {
            armor.put(slot, ItemDescriptor.empty(InventorySlot.armor(slot)));
        }
        return new InventorySnapshot(main, armor, ItemDescriptor.empty(InventorySlot.offhand()),
                0, 0, 0, InventoryFingerprint.compute(
                        main.stream().map(InventorySnapshot::stateOf).toList(),
                        ARMOR_ORDER.stream()
                                .map(slot -> stateOf(armor.get(slot)))
                                .toList(),
                        stateOf(ItemDescriptor.empty(InventorySlot.offhand())), 0));
    }

    private static InventoryFingerprint.SlotState stateOf(ItemDescriptor descriptor) {
        return new InventoryFingerprint.SlotState(
                descriptor.itemId() == null ? "" : descriptor.itemId().toString(),
                descriptor.count(), descriptor.damage(), descriptor.maxDamage(), 0);
    }

    public List<ItemDescriptor> mainInventory() {
        return mainInventory;
    }

    /**
     * Read-only view of main slots {@code 0..8}.
     */
    public List<ItemDescriptor> hotbar() {
        return Collections.unmodifiableList(mainInventory.subList(0, HOTBAR_SIZE));
    }

    public Map<EquipmentSlot, ItemDescriptor> armor() {
        return armor;
    }

    public ItemDescriptor offhand() {
        return offhand;
    }

    /**
     * Descriptor under the selected hotbar slot.
     */
    public ItemDescriptor mainHand() {
        return mainInventory.get(selectedHotbarSlot);
    }

    public int selectedHotbarSlot() {
        return selectedHotbarSlot;
    }

    public Set<ItemCapability> capabilities() {
        return capabilities;
    }

    public long revision() {
        return revision;
    }

    public long sourceTick() {
        return sourceTick;
    }

    public InventoryFingerprint fingerprint() {
        return fingerprint;
    }
}
