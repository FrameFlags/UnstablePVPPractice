package com.frameflags.unstablepvppractice.primebot.tuning;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable set of every loaded profile and kit.
 *
 * <p>The code built-ins are the final fallback. A datapack overlay is applied
 * on top; the result is published with one volatile write so a spawn either
 * sees the whole old registry or the whole new one. Existing bots keep the
 * {@link BotProfile} object they spawned with, so a reload cannot change a
 * fight already in progress.
 */
public final class TuningRegistry {

    private static final TuningRegistry BUILT_INS = buildBuiltIns();

    private static volatile TuningRegistry active = BUILT_INS;

    private final Map<String, BotProfile> profiles;
    private final Map<String, KitDefinition> kits;
    private final Map<String, BotDefinition> bots;

    private TuningRegistry(Map<String, BotProfile> profiles,
                           Map<String, KitDefinition> kits,
                           Map<String, BotDefinition> bots) {
        this.profiles = Collections.unmodifiableMap(new LinkedHashMap<>(profiles));
        this.kits = Collections.unmodifiableMap(new LinkedHashMap<>(kits));
        this.bots = Collections.unmodifiableMap(new LinkedHashMap<>(bots));
    }

    public static TuningRegistry builtIns() {
        return BUILT_INS;
    }

    public static TuningRegistry active() {
        return active;
    }

    public static void install(TuningRegistry registry) {
        active = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Applies datapack definitions over the built-ins. An override may replace
     * a built-in id or add a new one; absent ids keep their built-in value.
     */
    public static TuningRegistry overlay(Map<String, BotProfile> profileOverrides,
                                         Map<String, KitDefinition> kitOverrides) {
        return overlay(profileOverrides, kitOverrides, Map.of(), Map.of());
    }

    /**
     * Full precedence chain: code built-ins, then saved config kits, then
     * datapack kits. A datapack kit with a saved kit's id wins, which matches
     * the reload order and keeps a pack authoritative for its own ids.
     */
    public static TuningRegistry overlay(Map<String, BotProfile> profileOverrides,
                                         Map<String, KitDefinition> kitOverrides,
                                         Map<String, KitDefinition> savedKits) {
        return overlay(profileOverrides, kitOverrides, savedKits, Map.of());
    }

    /**
     * Same chain plus datapack bot templates. Templates have no code built-in
     * because the shipped example is a data file like any other pack's.
     */
    public static TuningRegistry overlay(Map<String, BotProfile> profileOverrides,
                                         Map<String, KitDefinition> kitOverrides,
                                         Map<String, KitDefinition> savedKits,
                                         Map<String, BotDefinition> botOverrides) {
        Objects.requireNonNull(profileOverrides, "profileOverrides");
        Objects.requireNonNull(kitOverrides, "kitOverrides");
        Objects.requireNonNull(savedKits, "savedKits");
        Objects.requireNonNull(botOverrides, "botOverrides");

        Map<String, BotProfile> mergedProfiles = new LinkedHashMap<>(BUILT_INS.profiles);
        mergedProfiles.putAll(profileOverrides);
        Map<String, KitDefinition> mergedKits = new LinkedHashMap<>(BUILT_INS.kits);
        mergedKits.putAll(savedKits);
        mergedKits.putAll(kitOverrides);
        return new TuningRegistry(mergedProfiles, mergedKits, botOverrides);
    }

    /**
     * Returns a new registry with one kit installed over the active maps.
     * Used by {@code save_kit}, which must not drop datapack or saved entries
     * that are already loaded.
     */
    public TuningRegistry withKit(KitDefinition kit) {
        Objects.requireNonNull(kit, "kit");
        Map<String, KitDefinition> merged = new LinkedHashMap<>(kits);
        merged.put(kit.id(), kit);
        return new TuningRegistry(profiles, merged, bots);
    }

    /**
     * Returns a new registry with one bot template installed. Used by the
     * in-engine test so it can prove the spawn path without shipping a
     * team-specific data file.
     */
    public TuningRegistry withBot(BotDefinition bot) {
        Objects.requireNonNull(bot, "bot");
        Map<String, BotDefinition> merged = new LinkedHashMap<>(bots);
        merged.put(bot.id(), bot);
        return new TuningRegistry(profiles, kits, merged);
    }

    public Optional<BotProfile> profile(String id) {
        return Optional.ofNullable(profiles.get(id));
    }

    public Optional<KitDefinition> kit(String id) {
        return Optional.ofNullable(kits.get(id));
    }

    public Set<String> profileIds() {
        return profiles.keySet();
    }

    public Set<String> kitIds() {
        return kits.keySet();
    }

    public Optional<BotDefinition> bot(String id) {
        return Optional.ofNullable(bots.get(id));
    }

    public Set<String> botIds() {
        return bots.keySet();
    }

    /**
     * Resolves a profile id with a safe fallback. Used by the programmatic
     * spawn path, which must never fail because a datapack removed a profile.
     */
    public BotProfile profileOrDefault(String id) {
        BotProfile profile = profiles.get(id);
        if (profile != null) {
            return profile;
        }
        profile = profiles.get("intermediate");
        if (profile != null) {
            return profile;
        }
        profile = profiles.get("default");
        if (profile != null) {
            return profile;
        }
        return profiles.values().iterator().next();
    }

    public KitDefinition kitOrDefault(String id) {
        KitDefinition kit = kits.get(id);
        if (kit != null) {
            return kit;
        }
        kit = kits.get("none");
        if (kit != null) {
            return kit;
        }
        return KitDefinition.none();
    }

    private static TuningRegistry buildBuiltIns() {
        PlaystyleProfile duelist = PlaystyleProfile.defaults();
        // Perfect hands still need a standing mace habit; the JSON ships the same override.
        PlaystyleProfile masterDuelist = PlaystyleProfile.builder()
                .weight(GoalType.MACE_DIVE, 1.2)
                .build();

        Map<String, BotProfile> profiles = new LinkedHashMap<>();
        profiles.put("default", new BotProfile(
                "default", duelist, HumanizationSettings.PERFECT));
        profiles.put("novice", new BotProfile(
                "novice", duelist, new HumanizationSettings(10.0, 30, 0.18, 0.10)));
        profiles.put("intermediate", new BotProfile(
                "intermediate", duelist, new HumanizationSettings(5.0, 6, 0.08, 0.05)));
        profiles.put("expert", new BotProfile(
                "expert", duelist, new HumanizationSettings(2.0, 1, 0.02, 0.02)));
        profiles.put("master", new BotProfile(
                "master", masterDuelist, new HumanizationSettings(0.4, 0, 0.0, 0.0)));
        // APEX is the top tier: perfect humanization, so the mace difficulty
        // resolves to PERFECT and every mechanism runs at full precision.
        profiles.put("apex", new BotProfile(
                "apex", masterDuelist, HumanizationSettings.PERFECT));

        Map<String, KitDefinition> kits = new LinkedHashMap<>();
        kits.put("none", KitDefinition.none());
        kits.put("duelist", new KitDefinition("duelist", List.of(
                KitEntry.of("mainhand", "minecraft:iron_sword"),
                KitEntry.of("offhand", "minecraft:shield"),
                KitEntry.of("head", "minecraft:iron_helmet"),
                KitEntry.of("chest", "minecraft:iron_chestplate"),
                KitEntry.of("legs", "minecraft:iron_leggings"),
                KitEntry.of("feet", "minecraft:iron_boots"),
                KitEntry.of("hotbar.1", "minecraft:golden_apple", 8),
                KitEntry.of("hotbar.2", "minecraft:water_bucket"))));

        return new TuningRegistry(profiles, kits, Map.of());
    }
}
