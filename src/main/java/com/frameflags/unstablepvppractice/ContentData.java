package com.frameflags.unstablepvppractice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Plain data shapes and pure validation. Deliberately free of Minecraft classes so JUnit can test it. */
public final class ContentData {
    private ContentData() {
    }

    public static final class KitItem {
        public String item;
        public int count = 1;
        public Map<String, Integer> enchantments = new HashMap<>();
    }

    public static final class KitDef {
        public String id;
        public String name;
        public List<KitItem> items = new ArrayList<>();
        public double health_bonus;
        public double damage_bonus;
        public double speed_bonus;
    }

    public static final class KitFile {
        public List<KitDef> kits = new ArrayList<>();
    }

    public static final class WaveDef {
        public String kind;
        public int count;
    }

    public static final class LevelDef {
        public int id;
        public String name;
        public String description;
        public List<WaveDef> waves = new ArrayList<>();
    }

    public static final class LevelFile {
        public List<LevelDef> levels = new ArrayList<>();
    }

    private static final String ID_PATTERN = "^[a-z0-9_.-]+:[a-z0-9_./-]+$";

    public static List<String> validateLevels(LevelFile levelFile) {
        List<String> errors = new ArrayList<>();
        if (levelFile == null || levelFile.levels == null || levelFile.levels.isEmpty()) {
            errors.add("levels: no level definitions");
            return errors;
        }
        Set<Integer> ids = new HashSet<>();
        for (LevelDef level : levelFile.levels) {
            if (level == null) {
                errors.add("levels: null entry");
                continue;
            }
            if (level.id < 1) {
                errors.add("levels: id out of range " + level.id);
            } else if (!ids.add(level.id)) {
                errors.add("levels: duplicate id " + level.id);
            }
            if (level.waves == null || level.waves.isEmpty()) {
                errors.add("levels: " + level.id + " has no waves");
            } else {
                int total = 0;
                for (WaveDef wave : level.waves) {
                    if (wave == null) {
                        errors.add("levels: " + level.id + " has a null wave");
                        continue;
                    }
                    if (!"normal".equals(wave.kind) && !"elite".equals(wave.kind) && !"null".equals(wave.kind)) {
                        errors.add("levels: " + level.id + " has invalid wave kind " + wave.kind);
                    }
                    if (wave.count < 1 || wave.count > 10000) {
                        errors.add("levels: " + level.id + " has invalid wave count " + wave.count);
                    }
                    total += wave.count;
                }
                if (total < 1 || total > 10000) {
                    errors.add("levels: " + level.id + " has invalid total soldier count " + total);
                }
            }
        }
        return errors;
    }

    /** Legacy combined validation used by old tests/callers. */
    public static List<String> validate(KitFile kitFile, LevelFile levelFile) {
        List<String> errors = new ArrayList<>();
        if (kitFile == null || kitFile.kits == null || kitFile.kits.isEmpty()) {
            errors.add("kits: no kit definitions");
        } else {
            Set<String> ids = new HashSet<>();
            for (KitDef kit : kitFile.kits) {
                if (kit == null) { errors.add("kits: null entry"); continue; }
                if (kit.id == null || kit.id.isBlank()) errors.add("kits: missing id");
                else if (!ids.add(kit.id)) errors.add("kits: duplicate id " + kit.id);
                if (kit.items == null || kit.items.isEmpty()) {
                    errors.add("kits: " + kit.id + " has no items");
                } else {
                    for (KitItem item : kit.items) {
                        if (item == null) { errors.add("kits: " + kit.id + " has a null item"); continue; }
                        if (item.item == null || !item.item.matches(ID_PATTERN)) {
                            errors.add("kits: " + kit.id + " has invalid item id " + item.item);
                        }
                        if (item.count < 1 || item.count > 1024) {
                            errors.add("kits: " + kit.id + " has invalid count " + item.count);
                        }
                        if (item.enchantments != null) {
                            for (Map.Entry<String, Integer> enchant : item.enchantments.entrySet()) {
                                if (enchant.getKey() == null || !enchant.getKey().matches(ID_PATTERN)) {
                                    errors.add("kits: " + kit.id + " has invalid enchant id " + enchant.getKey());
                                }
                                Integer level = enchant.getValue();
                                if (level == null || level < 1 || level > 10) {
                                    errors.add("kits: " + kit.id + " has invalid enchant level " + level);
                                }
                            }
                        }
                    }
                }
            }
        }
        errors.addAll(validateLevels(levelFile));
        if (levelFile != null && levelFile.levels != null && levelFile.levels.size() != 10) {
            // keep old behavior for legacy callers
            errors.add("levels: expected 10 levels, got " + levelFile.levels.size());
        }
        return errors;
    }
}
