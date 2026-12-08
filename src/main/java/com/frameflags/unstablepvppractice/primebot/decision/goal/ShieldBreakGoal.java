package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Break the target's shield guard with an axe.
 *
 * <p>Only applicable against a blocking target inside melee reach and with a
 * shield-breaking weapon tracked. Because {@link MeleeEngageGoal} discounts
 * itself while a target blocks, this goal naturally wins the tie at reach and
 * the bot swaps to the axe approach.
 */
public final class ShieldBreakGoal implements TacticalGoal {

    /** Full utility at or inside this distance. */
    public static final double RANGE_FULL = 1.5;
    /** Utility reaches zero at this distance. */
    public static final double RANGE_ZERO = 4.5;

    @Override
    public GoalType type() {
        return GoalType.SHIELD_BREAK;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget()) return 0.0;
        GoalContext.KitFacts kit = context.kit();
        if (!kit.hasShieldBreak() || !kit.hasMeleeWeapon()) return 0.0;
        GoalContext.TargetFacts target = context.target();
        if (!target.blocking()) return 0.0;

        return UtilityCurve.inverseRamp(target.distance(), RANGE_FULL, RANGE_ZERO);
    }
}
