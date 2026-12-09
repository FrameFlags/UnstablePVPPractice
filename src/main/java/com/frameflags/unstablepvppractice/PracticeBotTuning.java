package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Small, conservative kit-aware bias on top of a difficulty profile, plus the
 * bounded residual lessons learned from recorded fights.
 *
 * <p>Only a bot's <em>capabilities</em> are considered (what the kit carries),
 * never the situation - the decision engine's goal preconditions still decide
 * whether a tactic is actually available. Each goal gets at most one modest
 * multiplier, so a kit full of crystal items cannot compound into an
 * obsession. Learned multipliers are applied last and are themselves bounded
 * by {@link PracticeLearning}.
 */
public final class PracticeBotTuning {
    /** Modest enough to bias the ranking without overriding situational scores. */
    private static final double SHIELD_BREAK_BONUS = 1.15;
    private static final double RANGED_BONUS = 1.15;
    private static final double MACE_BONUS = 1.30;
    private static final double EXPLOSIVE_BONUS = 1.15;
    private static final double SUSTAIN_BONUS = 1.10;
    private static final double MELEE_BONUS = 1.05;

    private PracticeBotTuning() {
    }

    /** Returns {@code base} with kit-derived and learned goal weights. */
    public static BotProfile tune(BotProfile base, KitDefinition kit) {
        if (base == null) {
            return null;
        }
        PlaystyleProfile original = base.playstyle();
        EnumMap<GoalType, Double> weights = new EnumMap<>(GoalType.class);
        for (GoalType type : GoalType.values()) {
            weights.put(type, original.weight(type));
        }

        if (kit != null && !kit.isEmpty()) {
            Set<String> items = new HashSet<>();
            for (KitEntry entry : kit.entries()) {
                items.add(entry.itemId());
            }
            boolean axe = has(items, "axe");
            boolean shield = has(items, "shield");
            boolean bow = (has(items, "bow") || has(items, "crossbow")) && has(items, "arrow");
            boolean mace = has(items, "mace") || has(items, "wind_charge");
            boolean explosives = has(items, "end_crystal") || has(items, "respawn_anchor");
            boolean healing = has(items, "golden_apple") || has(items, "potion");
            boolean sword = has(items, "sword");

            if (axe && shield) {
                weights.merge(GoalType.SHIELD_BREAK, SHIELD_BREAK_BONUS, (a, b) -> a * b);
            }
            if (bow) {
                weights.merge(GoalType.RANGED_SUPPRESSION, RANGED_BONUS, (a, b) -> a * b);
            }
            if (mace) {
                weights.merge(GoalType.MACE_DIVE, MACE_BONUS, (a, b) -> a * b);
            }
            if (explosives) {
                weights.merge(GoalType.EXPLOSIVE_ASSAULT, EXPLOSIVE_BONUS, (a, b) -> a * b);
            }
            if (healing) {
                weights.merge(GoalType.SUSTAIN, SUSTAIN_BONUS, (a, b) -> a * b);
            }
            if (sword && !bow) {
                weights.merge(GoalType.MELEE_ENGAGE, MELEE_BONUS, (a, b) -> a * b);
            }
        }

        // Residual lessons from recorded fights, bounded in PracticeLearning.
        for (GoalType type : GoalType.values()) {
            double learned = PracticeLearning.multiplier(type);
            if (learned != 1.0) {
                weights.merge(type, learned, (a, b) -> a * b);
            }
        }

        PlaystyleProfile.Builder builder = PlaystyleProfile.builder();
        for (Map.Entry<GoalType, Double> entry : weights.entrySet()) {
            builder.weight(entry.getKey(), entry.getValue());
        }
        builder.commitMargin(original.commitMargin())
                .activityThreshold(original.activityThreshold())
                .scoreJitter(original.scoreJitter());
        return new BotProfile(base.id(), builder.build(), base.humanization(), base.bcAttack());
    }

    private static boolean has(Set<String> items, String suffix) {
        String tail = "_" + suffix;
        String namespaced = ":" + suffix;
        for (String id : items) {
            if (id.endsWith(tail) || id.endsWith(namespaced)) {
                return true;
            }
        }
        return false;
    }
}
