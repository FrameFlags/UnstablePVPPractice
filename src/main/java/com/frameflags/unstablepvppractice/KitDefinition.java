package com.frameflags.unstablepvppractice;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A validated kit loadout. Slots are unique by inventory index. */
public record KitDefinition(String id, String name, List<KitEntry> entries, int selectedHotbar,
                            double healthBonus, double damageBonus, double speedBonus) {
    public static final int MIN_HOTBAR = 0;
    public static final int MAX_HOTBAR = 8;

    public KitDefinition {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("kit id must not be blank");
        if (name == null || name.isBlank()) name = id;
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);
        if (selectedHotbar < MIN_HOTBAR || selectedHotbar > MAX_HOTBAR) {
            throw new IllegalArgumentException("selected hotbar must be 0..8: " + selectedHotbar);
        }
        Set<Integer> seen = new HashSet<>();
        for (KitEntry entry : entries) {
            if (!seen.add(entry.slot().inventoryIndex())) {
                throw new IllegalArgumentException("duplicate kit slot index " + entry.slot().inventoryIndex());
            }
        }
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
