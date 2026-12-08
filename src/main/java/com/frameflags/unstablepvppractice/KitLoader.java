package com.frameflags.unstablepvppractice;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loads PrimeBot-style kit JSON (slots + item components) and legacy simplified kits. */
public final class KitLoader {
    private static final Gson GSON = new Gson();

    private KitLoader() {
    }

    public static Map<String, KitDefinition> loadAll() {
        Map<String, KitDefinition> kits = new LinkedHashMap<>();
        // Preferred: new PrimeBot-style kit definitions.
        loadFile("/unstablepvppractice/kits/primebot_kits.json", kits, true);
        // Fallback/legacy: old simplified kits.json (kept for compatibility during migration).
        loadFile("/unstablepvppractice/kits.json", kits, false);
        return kits;
    }

    private static void loadFile(String path, Map<String, KitDefinition> kits, boolean isPrimeBotFormat) {
        try (InputStream stream = KitLoader.class.getResourceAsStream(path)) {
            if (stream == null) {
                UnstablePVPPractice.LOGGER.warn("[USP] Kit resource not found: {}", path);
                return;
            }
            JsonObject root = GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), JsonObject.class);
            JsonArray arr = root != null && root.has("kits") && root.get("kits").isJsonArray() ? root.getAsJsonArray("kits") : null;
            if (arr == null) {
                UnstablePVPPractice.LOGGER.warn("[USP] Kit resource has no kits array: {}", path);
                return;
            }
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                try {
                    KitDefinition def = isPrimeBotFormat ? parsePrimeBotKit(el.getAsJsonObject()) : parseLegacyKit(el.getAsJsonObject());
                    if (def != null && !kits.containsKey(def.id())) {
                        kits.put(def.id(), def);
                    }
                } catch (Exception e) {
                    UnstablePVPPractice.LOGGER.error("[USP] Failed to parse kit in {}: {}", path, e.getMessage());
                }
            }
        } catch (IOException e) {
            UnstablePVPPractice.LOGGER.error("[USP] Failed to read kit resource {}: {}", path, e.getMessage());
        }
    }

    static KitDefinition parsePrimeBotKit(JsonObject obj) {
        String id = str(obj, "id");
        String name = str(obj, "name");
        if (name == null || name.isBlank()) name = prettifyId(id);
        int selectedHotbar = obj.has("selected_hotbar") ? obj.get("selected_hotbar").getAsInt() : 0;
        double healthBonus = dbl(obj, "health_bonus", 0.0);
        double damageBonus = dbl(obj, "damage_bonus", 0.0);
        double speedBonus = dbl(obj, "speed_bonus", 0.0);
        List<KitEntry> entries = new ArrayList<>();
        JsonArray items = obj.has("items") && obj.get("items").isJsonArray() ? obj.getAsJsonArray("items") : new JsonArray();
        for (JsonElement itemEl : items) {
            if (!itemEl.isJsonObject()) continue;
            JsonObject it = itemEl.getAsJsonObject();
            String slot = str(it, "slot");
            String item = str(it, "item");
            if (slot == null || item == null) continue;
            int count = it.has("count") ? Math.max(1, it.get("count").getAsInt()) : 1;
            JsonObject components = it.has("components") && it.get("components").isJsonObject()
                    ? normalizeComponents(it.getAsJsonObject("components").deepCopy()) : new JsonObject();
            entries.add(new KitEntry(KitSlot.parse(slot), item, Math.min(64, count), components));
        }
        return new KitDefinition(id, name, entries, selectedHotbar, healthBonus, damageBonus, speedBonus);
    }

    static KitDefinition parseLegacyKit(JsonObject obj) {
        // Legacy schema: {id,name,health_bonus,damage_bonus,speed_bonus,items:[{item,count,enchantments:{...}}]}
        String id = str(obj, "id");
        String name = str(obj, "name");
        if (name == null || name.isBlank()) name = prettifyId(id);
        double healthBonus = dbl(obj, "health_bonus", 0.0);
        double damageBonus = dbl(obj, "damage_bonus", 0.0);
        double speedBonus = dbl(obj, "speed_bonus", 0.0);
        List<KitEntry> entries = new ArrayList<>();
        JsonArray items = obj.has("items") && obj.get("items").isJsonArray() ? obj.getAsJsonArray("items") : new JsonArray();
        int hotbar = 0;
        int inventory = 0;
        boolean hasArmor = false;
        for (JsonElement itemEl : items) {
            if (!itemEl.isJsonObject()) continue;
            JsonObject it = itemEl.getAsJsonObject();
            String item = str(it, "item");
            if (item == null) continue;
            int count = it.has("count") ? Math.max(1, it.get("count").getAsInt()) : 1;
            // Optional raw 1.21.1 components (potions, attributes, ...). Explicit
            // components win over the enchantment shorthand below.
            JsonObject components = it.has("components") && it.get("components").isJsonObject()
                    ? normalizeComponents(it.getAsJsonObject("components").deepCopy())
                    : new JsonObject();
            if (it.has("enchantments") && it.get("enchantments").isJsonObject()) {
                JsonObject ench = new JsonObject();
                for (Map.Entry<String, JsonElement> e : it.getAsJsonObject("enchantments").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) ench.addProperty(e.getKey(), e.getValue().getAsInt());
                }
                if (!ench.entrySet().isEmpty()) {
                    if (components.has("minecraft:enchantments")) {
                        UnstablePVPPractice.LOGGER.warn(
                                "[USP] kit {} item {}: explicit enchantments component overrides shorthand",
                                id, item);
                    } else {
                        JsonObject levels = new JsonObject();
                        levels.add("levels", ench);
                        components.add("minecraft:enchantments", levels);
                    }
                }
            }
            String slot;
            if (item.contains("helmet")) { slot = "head"; hasArmor = true; }
            else if (item.contains("chestplate")) { slot = "chest"; hasArmor = true; }
            else if (item.contains("leggings")) { slot = "legs"; hasArmor = true; }
            else if (item.contains("boots")) { slot = "feet"; hasArmor = true; }
            else if (item.contains("shield")) slot = "offhand";
            else if (hotbar < 9) slot = "hotbar." + (hotbar++);
            else if (inventory < 27) slot = "inventory." + (inventory++);
            else continue;
            try {
                entries.add(new KitEntry(KitSlot.parse(slot), item, Math.min(64, count), components));
            } catch (Exception ignored) {
            }
        }
        int selectedHotbar = entries.stream().anyMatch(e -> e.slot().inventoryIndex() == 0) ? 0 : 0;
        return new KitDefinition(id, name, entries, selectedHotbar, healthBonus, damageBonus, speedBonus);
    }

    private static String str(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : null;
    }

    private static double dbl(JsonObject obj, String key, double def) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsDouble() : def;
    }

    private static String prettifyId(String id) {
        if (id == null) return "Kit";
        String[] parts = id.replace('_', ' ').replace('-', ' ').split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.length() == 0 ? "Kit" : sb.toString();
    }

    /**
     * Normalize component JSON to be friendly to 1.21.1 ItemStack.CODEC.
     * PrimeBot 1.21.11 uses minecraft:enchantments as { "ench": level } in many cases;
     * 1.21.1 codec expects { "levels": { "ench": level } }.
     */
    static JsonObject normalizeComponents(JsonObject components) {
        if (components == null) return new JsonObject();
        JsonObject out = components.deepCopy();
        if (out.has("minecraft:enchantments") && out.get("minecraft:enchantments").isJsonObject()) {
            JsonObject ench = out.getAsJsonObject("minecraft:enchantments");
            boolean looksLikeLevels = ench.has("levels") && ench.get("levels").isJsonObject();
            if (!looksLikeLevels) {
                // Heuristic: if all values are primitives/numbers, treat as levels map.
                boolean allPrimitive = true;
                for (Map.Entry<String, JsonElement> e : ench.entrySet()) {
                    if (!e.getValue().isJsonPrimitive()) { allPrimitive = false; break; }
                }
                if (allPrimitive) {
                    JsonObject wrapped = new JsonObject();
                    wrapped.add("levels", ench);
                    out.add("minecraft:enchantments", wrapped);
                }
            }
        }
        return out;
    }
}
