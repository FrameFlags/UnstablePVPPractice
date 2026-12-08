package com.frameflags.unstablepvppractice;

import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.regex.Pattern;

/** One item placed into one inventory slot by a kit. Components kept as raw JSON for codec application. */
public record KitEntry(KitSlot slot, String itemId, int count, JsonObject components) {
    public static final Pattern ITEM_ID_PATTERN = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    public static final int MAX_COUNT = 64;

    public KitEntry {
        Objects.requireNonNull(slot, "slot");
        if (itemId == null || !ITEM_ID_PATTERN.matcher(itemId).matches()) {
            throw new IllegalArgumentException("item id must be namespaced: " + itemId);
        }
        if ("minecraft:air".equals(itemId)) {
            throw new IllegalArgumentException("air is not a kit item");
        }
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException("count must be within [1, " + MAX_COUNT + "]: " + count);
        }
        components = components == null ? new JsonObject() : components.deepCopy();
    }

    @Override
    public JsonObject components() {
        return components.deepCopy();
    }

    public boolean hasComponents() {
        return !components.isEmpty();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof KitEntry entry)) return false;
        return count == entry.count
                && slot.equals(entry.slot)
                && itemId.equals(entry.itemId)
                && components.toString().equals(entry.components.toString());
    }

    @Override
    public int hashCode() {
        return Objects.hash(slot, itemId, count, components.toString());
    }
}
