package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonObject;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One item placed into one inventory slot by a kit.
 *
 * <p>The item is stored as a namespaced string, not an {@code ItemStack}, so
 * parsing and schema validation do not need a live registry. {@code KitApplier}
 * resolves it at spawn time and skips items that the current mod set removed.
 *
 * <p>{@code components} is the raw vanilla item-component object. Keeping it
 * opaque here means enchantments, potion contents, charged projectiles and
 * modded components all work without a hardcoded allowlist. The codec only
 * sees it when the stack is materialised.
 *
 * <p>{@link JsonObject} does not define value equality, so this record overrides
 * {@link #equals(Object)} and {@link #hashCode()} using the serialised form.
 * The accessor returns a defensive copy so an entry cannot be mutated after it
 * has been validated.
 *
 * @param slot       target inventory slot
 * @param itemId     namespaced item id, e.g. {@code minecraft:iron_sword}
 * @param count      requested stack size {@code 1..64}, clamped to the item maximum
 * @param components item components, an empty object when none are needed
 */
public record KitEntry(KitSlot slot, String itemId, int count, JsonObject components) {

    public static final Pattern ITEM_ID_PATTERN =
            Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    public static final int MAX_COUNT = 64;

    public KitEntry {
        Objects.requireNonNull(slot, "slot");
        if (itemId == null || !ITEM_ID_PATTERN.matcher(itemId).matches()) {
            throw new IllegalArgumentException(
                    "item id must be namespaced and match " + ITEM_ID_PATTERN.pattern() + ": " + itemId);
        }
        if (itemId.equals("minecraft:air")) {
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
        if (this == other) {
            return true;
        }
        if (!(other instanceof KitEntry entry)) {
            return false;
        }
        return count == entry.count
                && slot.equals(entry.slot)
                && itemId.equals(entry.itemId)
                && components.toString().equals(entry.components.toString());
    }

    @Override
    public int hashCode() {
        return Objects.hash(slot, itemId, count, components.toString());
    }

    public static KitEntry of(String slot, String itemId) {
        return new KitEntry(KitSlot.parse(slot), itemId, 1, new JsonObject());
    }

    public static KitEntry of(String slot, String itemId, int count) {
        return new KitEntry(KitSlot.parse(slot), itemId, count, new JsonObject());
    }

    public static KitEntry of(String slot, String itemId, int count, JsonObject components) {
        return new KitEntry(KitSlot.parse(slot), itemId, count, components);
    }
}
