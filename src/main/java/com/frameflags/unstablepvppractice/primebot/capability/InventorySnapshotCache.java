package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Hybrid cache publishing immutable inventory snapshots.
 *
 * <p>Decision table per update:
 * <ul>
 *   <li>No prior snapshot: scan and publish revision 1.</li>
 *   <li>Fingerprint changed: scan and publish the next revision immediately.</li>
 *   <li>Fingerprint unchanged and fewer than ten ticks elapsed: return the
 *   same snapshot instance.</li>
 *   <li>Ten or more ticks since the last scan: rescan; publish only when
 *   descriptor state differs, otherwise keep the revision.</li>
 * </ul>
 *
 * <p>All methods are safe for server-thread use; updates are synchronized so
 * a concurrent read never observes a torn publication.
 */
public final class InventorySnapshotCache {

    /**
     * Ticks between safety rescans while the fingerprint is stable.
     */
    public static final long SAFETY_SCAN_INTERVAL_TICKS = 10L;

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private final ItemDescriptorExtractor extractor;

    private InventorySnapshot snapshot;
    private InventoryFingerprint fingerprint;
    private long lastScanTick;
    private long revision;

    public InventorySnapshotCache(ItemDescriptorExtractor extractor) {
        this.extractor = Objects.requireNonNull(extractor, "extractor");
    }

    /**
     * Cache backed by the default extractor.
     */
    public static InventorySnapshotCache defaults() {
        return new InventorySnapshotCache(ItemDescriptorExtractor.defaults());
    }

    /**
     * Latest published snapshot, or an empty snapshot before the first scan.
     */
    public synchronized InventorySnapshot current() {
        return snapshot == null ? InventorySnapshot.empty() : snapshot;
    }

    /**
     * Discards snapshot, fingerprint, and scan state. The next update starts
     * at revision 1 for the new lifecycle.
     */
    public synchronized void clear() {
        snapshot = null;
        fingerprint = null;
        revision = 0;
    }

    /**
     * Updates from the live inventory following the decision table.
     */
    public synchronized InventorySnapshot update(PlayerInventory inventory, int selectedHotbarSlot, long serverTick) {
        Objects.requireNonNull(inventory, "inventory");

        InventoryFingerprint observed = fingerprint(inventory, selectedHotbarSlot);
        if (snapshot == null || !observed.equals(fingerprint)) {
            return publish(scan(inventory, selectedHotbarSlot), observed, serverTick);
        }
        if (serverTick - lastScanTick < SAFETY_SCAN_INTERVAL_TICKS) {
            return snapshot;
        }

        ScannedState rescanned = scan(inventory, selectedHotbarSlot);
        if (sameState(snapshot, rescanned)) {
            fingerprint = observed;
            lastScanTick = serverTick;
            return snapshot;
        }
        return publish(rescanned, observed, serverTick);
    }

    private InventorySnapshot publish(ScannedState scanned, InventoryFingerprint observed, long serverTick) {
        revision += 1;
        snapshot = new InventorySnapshot(scanned.main(), scanned.armor(), scanned.offhand(),
                scanned.selectedSlot(), revision, serverTick, observed);
        fingerprint = observed;
        lastScanTick = serverTick;
        return snapshot;
    }

    private static boolean sameState(InventorySnapshot snapshot, ScannedState scanned) {
        if (!snapshot.mainInventory().equals(scanned.main())) {
            return false;
        }
        for (EquipmentSlot slot : InventorySnapshot.ARMOR_ORDER) {
            if (!snapshot.armor().get(slot).equals(scanned.armor().get(slot))) {
                return false;
            }
        }
        return snapshot.offhand().equals(scanned.offhand())
                && snapshot.selectedHotbarSlot() == scanned.selectedSlot();
    }

    private ScannedState scan(PlayerInventory inventory, int selectedHotbarSlot) {
        int selected = Math.max(0, Math.min(InventorySnapshot.HOTBAR_SIZE - 1, selectedHotbarSlot));
        List<ItemDescriptor> main = new ArrayList<>(InventorySnapshot.MAIN_SIZE);
        List<ItemStack> stacks;
        try {
            stacks = inventory.main;
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Inventory unreadable, publishing empties: {}", e.toString());
            stacks = null;
        }
        for (int index = 0; index < InventorySnapshot.MAIN_SIZE; index++) {
            ItemStack stack = stacks != null && index < stacks.size() ? stacks.get(index) : null;
            main.add(extractor.extract(stack, InventorySlot.main(index)));
        }

        Map<EquipmentSlot, ItemDescriptor> armor = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : InventorySnapshot.ARMOR_ORDER) {
            armor.put(slot, extractor.extract(equippedStack(inventory, slot), InventorySlot.armor(slot)));
        }
        ItemDescriptor offhand = extractor.extract(offhandStack(inventory), InventorySlot.offhand());
        return new ScannedState(main, armor, offhand, selected);
    }

    private static ItemStack equippedStack(PlayerInventory inventory, EquipmentSlot slot) {
        try {
            if (inventory.player != null) {
                return inventory.player.getEquippedStack(slot);
            }
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Equipped stack unreadable, defaulting to empty: {}", e.toString());
        }
        return null;
    }

    private static ItemStack offhandStack(PlayerInventory inventory) {
        try {
            if (inventory.player != null) {
                return inventory.player.getOffHandStack();
            }
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Offhand stack unreadable, defaulting to empty: {}", e.toString());
        }
        return null;
    }

    private static InventoryFingerprint fingerprint(PlayerInventory inventory, int selectedHotbarSlot) {
        List<InventoryFingerprint.SlotState> main = new ArrayList<>(InventorySnapshot.MAIN_SIZE);
        List<ItemStack> stacks = null;
        try {
            stacks = inventory.main;
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Inventory fingerprint degraded: {}", e.toString());
        }
        for (int index = 0; index < InventorySnapshot.MAIN_SIZE; index++) {
            ItemStack stack = stacks != null && index < stacks.size() ? stacks.get(index) : null;
            main.add(stateOf(stack));
        }
        List<InventoryFingerprint.SlotState> armor = new ArrayList<>(InventorySnapshot.ARMOR_ORDER.size());
        for (EquipmentSlot slot : InventorySnapshot.ARMOR_ORDER) {
            armor.add(stateOf(equippedStack(inventory, slot)));
        }
        return InventoryFingerprint.compute(main, armor, stateOf(offhandStack(inventory)),
                Math.max(0, Math.min(InventorySnapshot.HOTBAR_SIZE - 1, selectedHotbarSlot)));
    }

    private static InventoryFingerprint.SlotState stateOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return new InventoryFingerprint.SlotState("", 0, 0, 0, 0);
        }
        int componentsHash = 0;
        try {
            for (net.minecraft.component.Component<?> component : stack.getComponents()) {
                componentsHash = 31 * componentsHash + component.hashCode();
            }
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Component hash degraded: {}", e.toString());
        }
        String itemId;
        try {
            itemId = Registries.ITEM.getId(stack.getItem()).toString();
        } catch (Exception e) {
            itemId = "";
        }
        return new InventoryFingerprint.SlotState(itemId, stack.getCount(), stack.getDamage(),
                stack.getMaxDamage(), componentsHash);
    }

    private record ScannedState(List<ItemDescriptor> main, Map<EquipmentSlot, ItemDescriptor> armor,
                                ItemDescriptor offhand, int selectedSlot) {
    }
}
