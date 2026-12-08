package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;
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
            assertNotNull(arena.save_name, "save name missing for " + arena.id);
            assertNotNull(arena.layers, "layers missing for " + arena.id);
            assertFalse(arena.layers.isEmpty(), "empty layer stack for " + arena.id);
            assertNotNull(arena.biome, "biome missing for " + arena.id);
        }
    }

    @Test
    void baseSuperflatLevelTemplateIsBundled() {
        assertNotNull(ContentTest.class.getResource("/assets/unstablepvppractice/templates/level.dat"),
                "missing base level.dat template");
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
    void practiceKitLibraryCoversCorePvpModes() {
        Map<String, KitDefinition> kits = KitLoader.loadAll();
        for (String id : List.of("sword", "axe", "combo", "gapple", "nodebuff",
                "crystal_brawl", "web", "bow")) {
            assertTrue(kits.containsKey(id), "missing kit " + id);
        }
    }

    @Test
    void difficultiesAreAnAllowlist() {
        assertTrue(PracticeContent.isValidDifficulty("expert"));
        assertTrue(PracticeContent.isValidDifficulty("master"));
        assertFalse(PracticeContent.isValidDifficulty("cheater"));
        assertFalse(PracticeContent.isValidDifficulty(null));
    }

    @Test
    void kitAwareWeightingIsModestAndDoesNotCompound() {
        BotProfile base = new BotProfile("expert", PlaystyleProfile.defaults(),
                HumanizationSettings.PERFECT);

        KitDefinition axeShield = kit("test_axe",
                entry("hotbar.0", "minecraft:diamond_axe"),
                entry("offhand", "minecraft:shield"));
        BotProfile tunedAxe = PracticeBotTuning.tune(base, axeShield);
        assertTrue(tunedAxe.playstyle().weight(GoalType.SHIELD_BREAK)
                > base.playstyle().weight(GoalType.SHIELD_BREAK));

        KitDefinition bow = kit("test_bow",
                entry("hotbar.0", "minecraft:bow"),
                entry("hotbar.1", "minecraft:arrow"));
        BotProfile tunedBow = PracticeBotTuning.tune(base, bow);
        assertTrue(tunedBow.playstyle().weight(GoalType.RANGED_SUPPRESSION)
                > base.playstyle().weight(GoalType.RANGED_SUPPRESSION));

        // Crystal resources must produce exactly one bounded modifier.
        KitDefinition crystal = kit("test_crystal",
                entry("hotbar.0", "minecraft:end_crystal"),
                entry("hotbar.1", "minecraft:respawn_anchor"),
                entry("hotbar.2", "minecraft:glowstone"),
                entry("hotbar.3", "minecraft:obsidian"));
        BotProfile tunedCrystal = PracticeBotTuning.tune(base, crystal);
        double expected = base.playstyle().weight(GoalType.EXPLOSIVE_ASSAULT) * 1.15;
        assertEquals(expected, tunedCrystal.playstyle().weight(GoalType.EXPLOSIVE_ASSAULT), 1e-9);

        // An irrelevant kit leaves the profile untouched.
        KitDefinition plain = kit("test_plain", entry("hotbar.0", "minecraft:stick"));
        BotProfile tunedPlain = PracticeBotTuning.tune(base, plain);
        for (GoalType type : GoalType.values()) {
            assertEquals(base.playstyle().weight(type), tunedPlain.playstyle().weight(type),
                    "weight changed for " + type);
        }
    }

    private static KitEntry entry(String slot, String item) {
        return new KitEntry(KitSlot.parse(slot), item, 1, null);
    }

    private static KitDefinition kit(String id, KitEntry... entries) {
        return new KitDefinition(id, id, List.of(entries), 0, 0.0, 0.0, 0.0);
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
