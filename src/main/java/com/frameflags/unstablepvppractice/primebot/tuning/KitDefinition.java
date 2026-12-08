package com.frameflags.unstablepvppractice.primebot.tuning;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A complete, validated kit loadout.
 *
 * <p>Slots are unique by inventory index, so {@code mainhand} and
 * {@code hotbar.0} cannot both appear. The entry list is immutable and keeps
 * author order for diagnostics.
 *
 * @param id             datapack id, e.g. {@code duelist}
 * @param entries        item placements, possibly empty
 * @param selectedHotbar active hotbar slot {@code 0..8} after the kit applies
 */
public record KitDefinition(String id, List<KitEntry> entries, int selectedHotbar) {

    public static final int MIN_HOTBAR = 0;
    public static final int MAX_HOTBAR = 8;

    public KitDefinition {
        if (id == null || id.isBlank() || !BotProfile.ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "kit id must match " + BotProfile.ID_PATTERN.pattern() + ": " + id);
        }
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);
        if (selectedHotbar < MIN_HOTBAR || selectedHotbar > MAX_HOTBAR) {
            throw new IllegalArgumentException(
                    "selected hotbar must be within [" + MIN_HOTBAR + ", " + MAX_HOTBAR + "]: "
                            + selectedHotbar);
        }

        Set<Integer> seen = new HashSet<>();
        for (KitEntry entry : entries) {
            if (!seen.add(entry.slot().inventoryIndex())) {
                throw new IllegalArgumentException(
                        "duplicate kit slot index " + entry.slot().inventoryIndex()
                                + " (" + entry.slot().token() + ")");
            }
        }
        if (!entries.isEmpty() && !seen.contains(selectedHotbar)) {
            throw new IllegalArgumentException(
                    "selected hotbar slot " + selectedHotbar + " has no item");
        }
    }

    /**
     * Compatibility constructor for kits that keep the default hotbar selection.
     * Used by the code built-ins and by tests written before kits carried an
     * explicit selection.
     */
    public KitDefinition(String id, List<KitEntry> entries) {
        this(id, entries, 0);
    }

    /** The empty loadout used by a bare spawn. */
    public static KitDefinition none() {
        return new KitDefinition("none", List.of());
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
