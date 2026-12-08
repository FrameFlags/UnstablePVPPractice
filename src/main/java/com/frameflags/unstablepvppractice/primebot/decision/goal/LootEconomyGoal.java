package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Collect dropped loot when the area is quiet.
 *
 * <p>The strictest gate of any goal: it only scores when item entities are on
 * the ground nearby, no hostile is inside 16 blocks, and the synthesized
 * threat level is below combat importance. That combination is what keeps a
 * fresh, equipped bot reporting IDLE instead of inventing chores — "loot
 * economy" without loot is not a goal, it is a bug.
 */
public final class LootEconomyGoal implements TacticalGoal {

    /** Utility when loot is present and the area is clear. */
    public static final double LOOT_SCORE = 0.60;
    /** Threat severity at or above which looting is suspended. */
    public static final double MAX_THREAT_SEVERITY = 0.50;
    /** Target distance where the bot stops caring about loot. */
    public static final double SAFE_TARGET_DISTANCE_START = 24.0;
    /** Target distance where looting is fully suppressed. */
    public static final double SAFE_TARGET_DISTANCE_END = 40.0;

    @Override
    public GoalType type() {
        return GoalType.LOOT_ECONOMY;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (context.world().nearbyItemEntities() <= 0) return 0.0;
        GoalContext.ThreatFacts threat = context.threat();
        if (threat.highestSeverity() >= MAX_THREAT_SEVERITY) return 0.0;
        if (threat.hostileCountWithin16() > 0) return 0.0;

        double distanceFactor = 1.0;
        if (context.hasTarget()) {
            distanceFactor = UtilityCurve.ramp(
                context.target().distance(), SAFE_TARGET_DISTANCE_START, SAFE_TARGET_DISTANCE_END);
        }

        return UtilityCurve.clamp01(LOOT_SCORE * distanceFactor);
    }
}
