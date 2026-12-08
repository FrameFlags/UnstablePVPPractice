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

    /**
     * One selectable arena: metadata plus the superflat palette its world is
     * generated with. Layers are listed top-down (surface first, bedrock last).
     */
    public static final class ArenaDef {
        public String id;
        public String name;
        public String description;
        public String icon;
        /** Folder name of this arena's save under saves/. */
        public String save_name;
        /** Spawn point inside the flat world. */
        public Integer spawn_x;
        public Integer spawn_y;
        public Integer spawn_z;
        /** World border distance from spawn, in blocks. */
        public Double border_radius;
        /** Flat-generator biome id. */
        public String biome;
        /** Top-down layer stack. */
        public List<ArenaLayer> layers;
    }

    /** One flat-generator layer: a block id repeated {@code height} times. */
    public static final class ArenaLayer {
        public String block;
        public int height;
    }

    public static final class ArenaFile {
        public List<ArenaDef> arenas = new ArrayList<>();
    }

    private static final String ARENA_ID_PATTERN = "^[a-z0-9_]+$";

    public static List<String> validateArenas(ArenaFile arenaFile) {
        List<String> errors = new ArrayList<>();
        if (arenaFile == null || arenaFile.arenas == null || arenaFile.arenas.isEmpty()) {
            errors.add("arenas: no arena definitions");
            return errors;
        }
        Set<String> ids = new HashSet<>();
        for (ArenaDef arena : arenaFile.arenas) {
            if (arena == null) {
                errors.add("arenas: null entry");
                continue;
            }
            if (arena.id == null || !arena.id.matches(ARENA_ID_PATTERN)) {
                errors.add("arenas: invalid id " + arena.id);
            } else if (!ids.add(arena.id)) {
                errors.add("arenas: duplicate id " + arena.id);
            }
            if (arena.name == null || arena.name.isBlank()) {
                errors.add("arenas: " + arena.id + " has no name");
            }
            checkId(errors, "arenas: " + arena.id + " icon", arena.icon);
            if (arena.save_name == null || arena.save_name.isBlank()
                    || arena.save_name.contains("..") || arena.save_name.contains("/")
                    || arena.save_name.contains("\\")) {
                errors.add("arenas: " + arena.id + " has invalid save_name " + arena.save_name);
            }
            boolean anySpawn = arena.spawn_x != null || arena.spawn_y != null || arena.spawn_z != null;
            boolean allSpawn = arena.spawn_x != null && arena.spawn_y != null && arena.spawn_z != null;
            if (anySpawn && !allSpawn) {
                errors.add("arenas: " + arena.id + " must set all of spawn_x/spawn_y/spawn_z or none");
            }
            if (arena.border_radius != null
                    && (arena.border_radius < 32.0 || arena.border_radius > 29999984.0)) {
                errors.add("arenas: " + arena.id + " border_radius out of range: " + arena.border_radius);
            }
            if (arena.biome == null || !ID_PATTERN.matcher(arena.biome).matches()) {
                errors.add("arenas: " + arena.id + " has invalid biome " + arena.biome);
            }
            if (arena.layers == null || arena.layers.isEmpty()) {
                errors.add("arenas: " + arena.id + " has no layers");
            } else {
                int total = 0;
                for (ArenaLayer layer : arena.layers) {
                    if (layer == null || layer.block == null
                            || !ID_PATTERN.matcher(layer.block).matches()) {
                        errors.add("arenas: " + arena.id + " has an invalid layer block");
                        continue;
                    }
                    if (layer.height < 1 || layer.height > 256) {
                        errors.add("arenas: " + arena.id + " layer height out of range: "
                                + layer.block + " x" + layer.height);
                    }
                    total += Math.max(0, layer.height);
                }
                if (total > 384) {
                    errors.add("arenas: " + arena.id + " layer stack too tall: " + total);
                }
            }
        }
        return errors;
    }

    private static void checkId(List<String> errors, String label, String value) {
        if (value == null || !value.matches(ID_PATTERN)) {
            errors.add(label + " has invalid id " + value);
        }
    }
}
