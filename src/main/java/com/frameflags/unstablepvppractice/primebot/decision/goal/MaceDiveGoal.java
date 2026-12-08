package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Set up a mace dive or smash.
 *
 * <p>Requires a smash-capable weapon and a target in the 10..28 block opener
 * band. The lift gate is strict: an elytra plus fireworks can climb at any
 * band distance, a wind charge alone only works inside seven blocks, and an
 * already-deployed glide always counts. Without one of those a dive is a
 * fantasy, so utility collapses to a fifth. This is what keeps a bot with a
 * mace but no real lift from picking MACE_DIVE over a perfectly good sword.
 *
 * <p>The wind-charge band has a floor at one block — inside the target's own
 * hitbox the dive scores zero — and is full from {@link #GROUND_LIFT_FULL}
 * out to {@link #GROUND_LIFT_RANGE}. Point-blank diving wins over melee once
 * the ramp beats the inverse-ramp melee curve, which is what HT1 mace play
 * looks like ("small wind boosts in ground fights", Voyeo, 8 Advanced Tips).
 * The original 2.8/4.0 pair predates the current melee pass and is kept
 * nowhere in this version of the curve.
 */
public final class MaceDiveGoal implements TacticalGoal {

    /** Opener band lower shoulder start. */
    public static final double BAND_A = 6.0;
    /** Full opener band begins here. */
    public static final double BAND_B = 10.0;
    /** Full opener band ends here. */
    public static final double BAND_C = 28.0;
    /** Opener band upper shoulder ends here. */
    public static final double BAND_D = 40.0;
    /** A wind charge alone cannot open from farther than this. */
    public static final double GROUND_LIFT_RANGE = 7.0;
    /**
     * The point-blank control rework. The old band (2.8/4.0) existed because a
     * wind charge at sword reach used to steal every engagement and the bot
     * launched past its own swings; that measurement was taken before the
     * current melee pass (charged crits, eat-under-pressure, axe latch), which
     * is why the band is small again. HT1 mace play is a close-range game:
     * Voyeo's 8 Advanced Tips guide ("small wind boosts in ground fights are
     * the most reliable way to crack a near-even ground fight"), and the maces
     * deal smash-tier damage off a tiny rise. The zero cells at literal
     * point-blank stay zero so the dive never fires from inside the target's
     * hitbox.
     */
    public static final double GROUND_LIFT_FLOOR = 1.0;
    /** Full ground-lift score from here out to {@link #GROUND_LIFT_RANGE}. */
    public static final double GROUND_LIFT_FULL = 3.0;
    /** Multiplier when nothing can provide altitude. */
    public static final double NO_LIFT_FACTOR = 0.20;
    /** Multiplier for an unseen target. */
    public static final double UNSEEN_FACTOR = 0.30;
    /**
     * Penalty applied when the target is mid-use (eating, charging a draw,
     * mid-swing item use). An enemy committed to an animation cannot react to
     * an opener, so the close-range wind-charge launch donates ground for no
     * extra damage — the melee trade that needs no flight is correct here.
     */
    public static final double MID_USE_PENALTY = 0.70;
    /**
     * Multiplier while the target is actively blocking. A raised shield eats
     * the whole smash, and {@link ShieldBreakGoal} already owns that state.
     * Once the axe disables the guard the factor is gone, so the same dive
     * scores full again — the stun slam falls out of the two goals meeting,
     * with no second state machine.
     */
    public static final double BLOCKING_FACTOR = 0.35;

    @Override
    public GoalType type() {
        return GoalType.MACE_DIVE;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget() || !context.kit().hasSmashWeapon()) return 0.0;
        GoalContext.TargetFacts target = context.target();

        boolean elytraLift = context.kit().hasElytra() && context.kit().hasFirework();
        // A wind charge is a jump opener: it needs feet on a block. Airborne
        // or swimming, the point-blank band must not keep MACE_DIVE ahead of
        // the sword, or the bot never swings while it bobs in water.
        boolean groundLift = context.kit().hasPropulsion()
                && context.self().onGround()
                && target.distance() <= GROUND_LIFT_RANGE;
        boolean canLift = context.self().gliding() || elytraLift || groundLift;
        // A wind charge is a point-blank lift too, but inside sword reach it
        // only throws the bot away from free hits. Ramp it in from melee reach
        // and keep the full score from three blocks out to the seven-block cap.
        double band = groundLift
                ? UtilityCurve.ramp(target.distance(), GROUND_LIFT_FLOOR, GROUND_LIFT_FULL)
                : UtilityCurve.trapezoid(target.distance(), BAND_A, BAND_B, BAND_C, BAND_D);
        double setup = canLift ? 1.0 : NO_LIFT_FACTOR;
        double awareness = target.visible() ? 1.0 : UNSEEN_FACTOR;
        // An enemy mid-item-use cannot answer the jump; the melee trade is correct now.
        double midUse = target.usingItem() ? MID_USE_PENALTY : 1.0;
        double blocking = target.blocking() ? BLOCKING_FACTOR : 1.0;

        return UtilityCurve.clamp01(band * setup * awareness * midUse * blocking);
    }
}
