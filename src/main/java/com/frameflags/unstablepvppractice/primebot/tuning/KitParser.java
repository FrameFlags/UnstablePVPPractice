package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Strict parser for {@code data/primebot/kits/<id>.json}.
 *
 * <p>The schema is deliberately small: slot, item id, count and an opaque
 * component object. Components are not decoded here; the vanilla item codec
 * validates them when the stack is materialised, so a broken component only
 * skips one item instead of rejecting the whole kit.
 */
public final class KitParser {

    private static final Set<String> ROOT_KEYS = Set.of("id", "items", "selected_hotbar");
    private static final Set<String> ITEM_KEYS = Set.of("slot", "item", "count", "components");

    private KitParser() {}

    public static KitDefinition parse(String expectedId, String json) throws TuningValidationException {
        if (expectedId == null || expectedId.isBlank()) {
            throw new TuningValidationException("kit filename must not be blank");
        }
        if (json == null || json.isBlank()) {
            throw new TuningValidationException("kit is empty");
        }

        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException e) {
            throw new TuningValidationException("invalid JSON: " + e.getMessage(), e);
        }
        if (!root.isJsonObject()) {
            throw new TuningValidationException("root must be a JSON object");
        }
        return parse(expectedId, root.getAsJsonObject());
    }

    public static KitDefinition parse(String expectedId, JsonObject root) throws TuningValidationException {
        rejectUnknown(root, ROOT_KEYS, "kit");

        JsonElement idElement = root.get("id");
        if (idElement == null || idElement.isJsonNull() || !idElement.isJsonPrimitive()
                || !idElement.getAsJsonPrimitive().isString()) {
            throw new TuningValidationException("kit.id must be a string");
        }
        String id = idElement.getAsString();
        if (!id.equals(expectedId)) {
            throw new TuningValidationException(
                    "kit.id '" + id + "' does not match filename '" + expectedId + "'");
        }

        int selectedHotbar = root.has("selected_hotbar")
                ? requireInt(root.get("selected_hotbar"), "kit.selected_hotbar",
                        KitDefinition.MIN_HOTBAR, KitDefinition.MAX_HOTBAR)
                : 0;

        JsonElement itemsElement = root.get("items");
        if (itemsElement == null || itemsElement.isJsonNull() || !itemsElement.isJsonArray()) {
            throw new TuningValidationException("kit.items must be an array");
        }

        List<KitEntry> entries = new ArrayList<>();
        JsonArray items = itemsElement.getAsJsonArray();
        for (int i = 0; i < items.size(); i++) {
            JsonElement element = items.get(i);
            String path = "kit.items[" + i + "]";
            if (element == null || !element.isJsonObject()) {
                throw new TuningValidationException(path + " must be an object");
            }
            JsonObject item = element.getAsJsonObject();
            rejectUnknown(item, ITEM_KEYS, path);

            String slotToken = requireString(item, "slot", path);
            String itemId = requireString(item, "item", path);
            int count = item.has("count")
                    ? requireInt(item.get("count"), path + ".count", 1, KitEntry.MAX_COUNT)
                    : 1;
            JsonObject components = requireComponents(item, path);

            try {
                entries.add(new KitEntry(KitSlot.parse(slotToken), itemId, count, components));
            } catch (IllegalArgumentException e) {
                throw new TuningValidationException(path + ": " + e.getMessage(), e);
            }
        }

        try {
            return new KitDefinition(id, entries, selectedHotbar);
        } catch (IllegalArgumentException e) {
            throw new TuningValidationException("kit: " + e.getMessage(), e);
        }
    }

    private static JsonObject requireComponents(JsonObject item, String path)
            throws TuningValidationException {
        JsonElement element = item.get("components");
        if (element == null) {
            return new JsonObject();
        }
        if (element.isJsonNull() || !element.isJsonObject()) {
            throw new TuningValidationException(path + ".components must be an object");
        }
        return element.getAsJsonObject();
    }

    private static void rejectUnknown(JsonObject object, Set<String> allowed, String path)
            throws TuningValidationException {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw new TuningValidationException(path + "." + key + ": unknown field");
            }
        }
    }

    private static String requireString(JsonObject object, String key, String path)
            throws TuningValidationException {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw new TuningValidationException(path + "." + key + " must be a string");
        }
        return element.getAsString();
    }

    private static int requireInt(JsonElement element, String path, int min, int max)
            throws TuningValidationException {
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new TuningValidationException(path + " must be an integer");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value) || value != Math.rint(value)) {
            throw new TuningValidationException(path + " must be a whole number: " + value);
        }
        if (value < min || value > max) {
            throw new TuningValidationException(
                    path + " must be within [" + min + ", " + max + "]: " + value);
        }
        return (int) value;
    }
}
