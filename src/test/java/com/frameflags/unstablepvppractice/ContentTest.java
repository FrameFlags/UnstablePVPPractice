package com.frameflags.unstablepvppractice;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContentTest {
    private static final Gson GSON = new Gson();

    private static <T> T read(String path, Class<T> type) {
        InputStream stream = ContentTest.class.getResourceAsStream(path);
        assertNotNull(stream, "missing resource " + path);
        return GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), type);
    }

    @Test
    void bundledLevelsAreValid() {
        ContentData.LevelFile levels = read("/unstablepvppractice/levels.json", ContentData.LevelFile.class);
        List<String> errors = ContentData.validateLevels(levels);
        assertTrue(errors.isEmpty(), () -> "level errors: " + errors);
        assertFalse(levels.levels.isEmpty());
    }

    @Test
    void bundledArenasAreValid() {
        ContentData.ArenaFile arenas = read("/unstablepvppractice/arenas.json", ContentData.ArenaFile.class);
        List<String> errors = ContentData.validateArenas(arenas);
        assertTrue(errors.isEmpty(), () -> "arena errors: " + errors);
        assertTrue(arenas.arenas.size() >= 6, "expected six arenas");
        for (ContentData.ArenaDef arena : arenas.arenas) {
            assertNotNull(arena.id);
            assertNotNull(arena.name);
            assertTrue(arena.icon.startsWith("minecraft:"), "icon should be namespaced: " + arena.icon);
            assertNotNull(arena.world, "world resource missing for " + arena.id);
            assertNotNull(arena.save_name, "save name missing for " + arena.id);
            assertNotNull(ContentTest.class.getResource(arena.world),
                    "bundled world zip missing: " + arena.world);
        }
    }

    @Test
    void bundledArenaWorldsContainLevelAndRegionData() throws Exception {
        ContentData.ArenaFile arenas = read("/unstablepvppractice/arenas.json", ContentData.ArenaFile.class);
        for (ContentData.ArenaDef arena : arenas.arenas) {
            try (InputStream in = ContentTest.class.getResourceAsStream(arena.world)) {
                assertNotNull(in, "missing world zip " + arena.world);
                boolean level = false;
                int regions = 0;
                try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(in)) {
                    java.util.zip.ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        String name = entry.getName();
                        if (name.endsWith("level.dat")) {
                            level = true;
                        }
                        if (name.contains("/region/") && name.endsWith(".mca")) {
                            regions++;
                        }
                    }
                }
                assertTrue(level, arena.id + " world has no level.dat");
                assertTrue(regions > 0, arena.id + " world has no region files");
            }
        }
    }

    @Test
    void invalidArenaDefinitionsAreRejected() {
        ContentData.ArenaFile file = new ContentData.ArenaFile();
        ContentData.ArenaDef bad = new ContentData.ArenaDef();
        bad.id = "Bad Id!";
        bad.name = "";
        bad.icon = "not an id";
        file.arenas.add(bad);
        List<String> errors = ContentData.validateArenas(file);
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("invalid id")));
    }

    @Test
    void primeBotKitsLoadAndHaveCorePracticeKits() {
        Map<String, KitDefinition> kits = KitLoader.loadAll();
        assertFalse(kits.isEmpty(), "no kits loaded");
        assertTrue(kits.containsKey("nethpot"), "missing nethpot");
        assertTrue(kits.containsKey("uhc"), "missing uhc");
        assertTrue(kits.containsKey("mace"), "missing mace");
        for (KitDefinition kit : kits.values()) {
            assertNotNull(kit.id());
            assertFalse(kit.entries().isEmpty(), kit.id() + " has no entries");
            for (KitEntry entry : kit.entries()) {
                assertTrue(KitEntry.ITEM_ID_PATTERN.matcher(entry.itemId()).matches(), "bad item id: " + entry.itemId());
                assertTrue(entry.count() >= 1 && entry.count() <= 64);
                assertNotNull(entry.slot());
            }
        }
    }

    @Test
    void primeBotKitComponentsNormalizeEnchantments() {
        Map<String, KitDefinition> kits = KitLoader.loadAll();
        KitDefinition nethpot = kits.get("nethpot");
        assertNotNull(nethpot);
        boolean foundEnchants = nethpot.entries().stream().anyMatch(e -> e.hasComponents() && e.components().has("minecraft:enchantments"));
        assertTrue(foundEnchants, "expected enchantments in nethpot");
        nethpot.entries().stream()
                .filter(e -> e.hasComponents() && e.components().has("minecraft:enchantments"))
                .forEach(e -> {
                    var ench = e.components().getAsJsonObject("minecraft:enchantments");
                    assertTrue(ench.has("levels"), "enchantments should have levels wrapper for 1.21.1: " + e.itemId());
                });
    }

    @Test
    void legacyKitValidationStillWorks() {
        ContentData.KitFile kits = new ContentData.KitFile();
        ContentData.LevelFile levels = new ContentData.LevelFile();
        ContentData.LevelDef bad = new ContentData.LevelDef();
        bad.id = 99;
        bad.waves.add(new ContentData.WaveDef());
        bad.waves.get(0).kind = "dragon";
        bad.waves.get(0).count = 0;
        levels.levels.add(bad);
        List<String> errors = ContentData.validate(kits, levels);
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("invalid wave kind")));
    }
}
