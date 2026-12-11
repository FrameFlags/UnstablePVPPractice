package com.frameflags.unstablepvppractice;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loads and caches the bundled level/kit definitions. */
public final class PracticeContent {
    private static final Gson GSON = new Gson();
    private static final Map<String, KitDefinition> KITS = new LinkedHashMap<>();
    private static final Map<Integer, ContentData.LevelDef> LEVELS = new LinkedHashMap<>();
    private static final Map<String, ContentData.ArenaDef> ARENAS = new LinkedHashMap<>();
    private static final List<String> ERRORS = new ArrayList<>();

    private PracticeContent() {
    }

    public static void load() {
        KITS.clear();
        LEVELS.clear();
        ARENAS.clear();
        ERRORS.clear();

        Map<String, KitDefinition> loadedKits = KitLoader.loadAll();
        for (Map.Entry<String, KitDefinition> e : loadedKits.entrySet()) {
            KITS.put(e.getKey(), e.getValue());
        }
        ERRORS.addAll(validateKits(KITS));

        ContentData.ArenaFile arenaFile =
                read("/unstablepvppractice/arenas.json", ContentData.ArenaFile.class);
        ERRORS.addAll(ContentData.validateArenas(arenaFile));
        if (arenaFile != null && arenaFile.arenas != null) {
            for (ContentData.ArenaDef arena : arenaFile.arenas) {
                if (arena != null && arena.id != null) {
                    ARENAS.put(arena.id, arena);
                }
            }
        }

        ContentData.LevelFile levelFile = read("/unstablepvppractice/levels.json", ContentData.LevelFile.class);
        ERRORS.addAll(ContentData.validateLevels(levelFile));
        if (levelFile != null && levelFile.levels != null) {
            for (ContentData.LevelDef level : levelFile.levels) {
                if (level != null) {
                    LEVELS.put(level.id, level);
                }
            }
        }
    }

    private static List<String> validateKits(Map<String, KitDefinition> kits) {
        List<String> errors = new ArrayList<>();
        if (kits == null || kits.isEmpty()) {
            errors.add("kits: no kit definitions");
            return errors;
        }
        for (KitDefinition kit : kits.values()) {
            if (kit == null) { errors.add("kits: null entry"); continue; }
            if (kit.id() == null || kit.id().isBlank()) errors.add("kits: missing id");
            if (kit.entries() == null || kit.entries().isEmpty()) errors.add("kits: " + kit.id() + " has no items");
            for (KitEntry entry : kit.entries()) {
                if (entry == null) { errors.add("kits: " + kit.id() + " has null entry"); continue; }
                if (entry.itemId() == null || !KitEntry.ITEM_ID_PATTERN.matcher(entry.itemId()).matches()) {
                    errors.add("kits: " + kit.id() + " has invalid item id " + entry.itemId());
                }
                if (entry.count() < 1 || entry.count() > 64) {
                    errors.add("kits: " + kit.id() + " has invalid count " + entry.count());
                }
            }
        }
        return errors;
    }

    private static <T> T read(String path, Class<T> type) {
        try (InputStream stream = PracticeContent.class.getResourceAsStream(path)) {
            if (stream == null) {
                ERRORS.add("missing resource " + path);
                return null;
            }
            return GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), type);
        } catch (IOException e) {
            ERRORS.add("unreadable resource " + path + ": " + e.getMessage());
            return null;
        }
    }

    public static Collection<KitDefinition> kits() {
        return Collections.unmodifiableCollection(KITS.values());
    }

    public static Collection<ContentData.LevelDef> levels() {
        return Collections.unmodifiableCollection(LEVELS.values());
    }

    /** PrimeBot difficulty profiles offered in Match Setup, easiest first. */
    public static final List<String> DIFFICULTIES =
            List.of("novice", "intermediate", "expert", "master", "apex");

    public static boolean isValidDifficulty(String id) {
        return id != null && DIFFICULTIES.contains(id);
    }

    /** Human-readable difficulty label for the UI. */
    public static String difficultyName(String id) {
        if (id == null || id.isEmpty()) return "Expert";
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    public static Collection<ContentData.ArenaDef> arenas() {
        return Collections.unmodifiableCollection(ARENAS.values());
    }

    public static ContentData.ArenaDef arena(String id) {
        return ARENAS.get(id);
    }

    public static KitDefinition kit(String id) {
        return KITS.get(id);
    }

    public static ContentData.LevelDef level(int id) {
        return LEVELS.get(id);
    }

    public static List<String> errors() {
        return Collections.unmodifiableList(ERRORS);
    }
}
