package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Close distance and trade in melee range.
 *
 * <p>Requires a strike-capable weapon and a hostile target. The proximity
 * curve is full inside 3 blocks and dies at 24 — beyond that the bot should
 * be doing something about the approach before "engaging". Unseen targets
 * inside 8 blocks still pull (audible/sensed), farther ones do not.
 *
 * <p>Two tempering factors matter for correctness:
 * <ul>
 *   <li>blocking targets cut melee utility — the SHIELD_BREAK goal exists to
 *       answer a raised guard, and melee must yield to it</li>
 *   <li>a nearly-dead target gets a finish boost, so closing out a kill wins
 *       small score ties against starting a new fight</li>
 * </ul>
 */
public final class MeleeEngageGoal implements TacticalGoal {

    /** Full engagement inside this distance. */
    public static final double RANGE_FULL = 3.0;
    /** Engagement drops to zero at this distance. */
    public static final double RANGE_ZERO = 24.0;
    /** Multiplier for an unseen target that is still close. */
    public static final double UNSEEN_FACTOR = 0.35;
    /** Unseen targets beyond this distance are ignored. */
    public static final double UNSEEN_MAX_DISTANCE = 8.0;
    /**
     * Point-blank targets count as fully aware even when the visibility
     * raycast fails: at this range the opponent is touching the bot (the ray
     * can start inside their hitbox or hit the bot's own box), and recorded
     * fights showed PURSUIT outscoring MELEE at 1-2 blocks, so bots walked
     * instead of swinging.
     */
    public static final double POINT_BLANK_DISTANCE = 2.5;
    /** Multiplier while the target is actively blocking. */
    public static final double BLOCKING_FACTOR = 0.35;
    /** Target missing-health fraction where the finish boost starts. */
    public static final double FINISH_START = 0.60;
    /** Target missing-health fraction where the finish boost saturates. */
    public static final double FINISH_FULL = 0.90;
    /** Maximum multiplicative finish boost. */
    public static final double FINISH_BOOST = 0.50;

    @Override
    public GoalType type() {
        return GoalType.MELEE_ENGAGE;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget() || !context.kit().hasMeleeWeapon()) return 0.0;
        GoalContext.TargetFacts target = context.target();

        double proximity = UtilityCurve.inverseRamp(target.distance(), RANGE_FULL, RANGE_ZERO);
        double awareness = target.visible() || target.distance() <= POINT_BLANK_DISTANCE
            ? 1.0
            : (target.distance() <= UNSEEN_MAX_DISTANCE ? UNSEEN_FACTOR : 0.0);
        double blocking = target.blocking() ? BLOCKING_FACTOR : 1.0;
        double finish = 1.0 + FINISH_BOOST * UtilityCurve.ramp(
            1.0 - target.healthFraction(), FINISH_START, FINISH_FULL);

        return UtilityCurve.clamp01(proximity * awareness * blocking * finish);
    }
}
