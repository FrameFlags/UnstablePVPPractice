package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Hold mid range and press with a bow or crossbow.
 *
 * <p>The distance band is the whole point: too close and a bow is worse than
 * a sword, too far and arrows are a waste. The band is 7..16 blocks with
 * eased shoulders, so the bot starts pulling back out of melee range and
 * stops firing past 24. A blocking target halves the score — a raised shield
 * eats arrows, and the bot should prefer repositioning instead.
 *
 * <p>Ammunition is a hard gate, not a modifier: a bow with no arrows scores
 * zero so the executor never commits to an empty draw.
 */
public final class RangedSuppressionGoal implements TacticalGoal {

    /** Band lower shoulder start. */
    public static final double BAND_A = 4.0;
    /** Full band begins here. */
    public static final double BAND_B = 7.0;
    /** Full band ends here. */
    public static final double BAND_C = 16.0;
    /** Band upper shoulder ends here. */
    public static final double BAND_D = 24.0;
    /** Multiplier for an unseen target still within sensor range. */
    public static final double UNSEEN_FACTOR = 0.25;
    /** Unseen targets beyond this distance are ignored. */
    public static final double UNSEEN_MAX_DISTANCE = 10.0;
    /** Multiplier while the target is actively blocking. */
    public static final double BLOCKING_FACTOR = 0.50;

    @Override
    public GoalType type() {
        return GoalType.RANGED_SUPPRESSION;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget()
                || !context.kit().hasRangedWeapon()
                || !context.kit().hasRangedAmmo()) {
            return 0.0;
        }
        GoalContext.TargetFacts target = context.target();

        double band = UtilityCurve.trapezoid(target.distance(), BAND_A, BAND_B, BAND_C, BAND_D);
        double awareness = target.visible()
            ? 1.0
            : (target.distance() <= UNSEEN_MAX_DISTANCE ? UNSEEN_FACTOR : 0.0);
        double blocking = target.blocking() ? BLOCKING_FACTOR : 1.0;

        return UtilityCurve.clamp01(band * awareness * blocking);
    }
}
