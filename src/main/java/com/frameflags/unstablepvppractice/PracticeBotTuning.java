package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;

import java.util.HashSet;
import java.util.Set;

/**
 * Small, conservative kit-aware bias on top of a difficulty profile.
 *
 * <p>Only a bot's <em>capabilities</em> are considered (what the kit carries),
 * never the situation - the decision engine's goal preconditions still decide
 * whether a tactic is actually available. Each goal gets at most one modest
 * multiplier, so a kit full of crystal items cannot compound into an
 * obsession.</p>
 */
public final class PracticeBotTuning {
    /** Modest enough to bias the ranking without overriding situational scores. */
    private static final double SHIELD_BREAK_BONUS = 1.15;
    private static final double RANGED_BONUS = 1.15;
    private static final double MACE_BONUS = 1.10;
    private static final double EXPLOSIVE_BONUS = 1.15;
    private static final double SUSTAIN_BONUS = 1.10;
    private static final double MELEE_BONUS = 1.05;

    private PracticeBotTuning() {
    }

    /** Returns {@code base} with kit-derived goal weights; never null unless base is null. */
    public static BotProfile tune(BotProfile base, KitDefinition kit) {
        if (base == null || kit == null || kit.isEmpty()) {
            return base;
        }
        Set<String> items = new HashSet<>();
        for (KitEntry entry : kit.entries()) {
            items.add(entry.itemId());
        }

        PlaystyleProfile original = base.playstyle();
        PlaystyleProfile.Builder builder = PlaystyleProfile.builder();
        for (GoalType type : GoalType.values()) {
            builder.weight(type, original.weight(type));
        }
        builder.commitMargin(original.commitMargin())
                .activityThreshold(original.activityThreshold())
                .scoreJitter(original.scoreJitter());

        boolean axe = has(items, "axe");
        boolean shield = has(items, "shield");
        boolean bow = (has(items, "bow") || has(items, "crossbow")) && has(items, "arrow");
        boolean mace = has(items, "mace") || has(items, "wind_charge");
        boolean explosives = has(items, "end_crystal") || has(items, "respawn_anchor");
        boolean healing = has(items, "golden_apple") || has(items, "potion");
        boolean sword = has(items, "sword");

        if (axe && shield) {
            builder.weight(GoalType.SHIELD_BREAK,
                    original.weight(GoalType.SHIELD_BREAK) * SHIELD_BREAK_BONUS);
        }
        if (bow) {
            builder.weight(GoalType.RANGED_SUPPRESSION,
                    original.weight(GoalType.RANGED_SUPPRESSION) * RANGED_BONUS);
        }
        if (mace) {
            builder.weight(GoalType.MACE_DIVE,
                    original.weight(GoalType.MACE_DIVE) * MACE_BONUS);
        }
        if (explosives) {
            builder.weight(GoalType.EXPLOSIVE_ASSAULT,
                    original.weight(GoalType.EXPLOSIVE_ASSAULT) * EXPLOSIVE_BONUS);
        }
        if (healing) {
            builder.weight(GoalType.SUSTAIN,
                    original.weight(GoalType.SUSTAIN) * SUSTAIN_BONUS);
        }
        if (sword && !bow) {
            builder.weight(GoalType.MELEE_ENGAGE,
                    original.weight(GoalType.MELEE_ENGAGE) * MELEE_BONUS);
        }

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
