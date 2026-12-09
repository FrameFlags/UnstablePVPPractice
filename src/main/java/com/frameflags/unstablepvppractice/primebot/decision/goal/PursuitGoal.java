package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Keep closing on a hostile that is outside melee reach.
 *
 * <p>Melee engagement dies at 24 blocks and the bot used to stop there: the
 * target walked away, every goal scored zero, navigation reported "no target"
 * and the body froze. VexBot does the opposite — it re-targets from the whole
 * player list every tick and calls {@code chase()} with no distance gate, so a
 * fleeing player is followed until the server unloads them. This goal is that
 * missing middle band.
 *
 * <p>The band starts at 6 and is full from 10 to 48, fading to zero at 64.
 * Starting above melee's full range keeps the two curves from overlapping
 * inside swing reach, which matters because {@code GoalSelector} hysteresis
 * would otherwise hold PURSUIT forever and starve the melee controller, which
 * only engages on {@code MELEE_ENGAGE}. The fade describes a target the bot
 * can see; a visible target is always inside the 32-block scan.
 *
 * <p>An unseen target is memory, and memory does not fade with distance. The
 * decision factory only selects an occluded player within 8 blocks, so any
 * unseen target farther than that left the scan while being chased. That case
 * scores the full band at {@link #UNSEEN_FACTOR}: a target 200 blocks away is
 * still the fight, and a curve that reaches zero at 64 would make the bot idle
 * exactly when the player runs. Behind a hill or a wall the bot keeps walking
 * to the last known position instead of forgetting.
 *
 * <p>The default profile weights this goal at 0.60, below every attack goal.
 * Pursuit is a fallback, not a preference: when a bow, a mace setup or a
 * crystal is live, that option must win.
 */
public final class PursuitGoal implements TacticalGoal {

    /** Chase utility starts here. */
    public static final double BAND_A = 6.0;
    /**
     * Inside this distance pursuit stops scoring: chasing is for closing
     * distance, and a bot that keeps walking onto the opponent's exact
     * position instead of fighting reads as mindless. Melee/sustain own
     * this range.
     */
    public static final double MIN_DISTANCE = 4.0;
    /** Chase utility is full from here. */
    public static final double BAND_B = 10.0;
    /** Chase utility starts to fade here. */
    public static final double BAND_C = 48.0;
    /** Chase utility reaches zero here for a visible target. */
    public static final double BAND_D = 64.0;
    /**
     * An unseen target past this distance is out of the entity scan, not
     * merely behind terrain. Matches the occluded selection cap in
     * {@code GoalContextFactory}; the goal stays pure, so the value is repeated
     * here rather than imported from the Minecraft-coupled factory.
     */
    public static final double UNSEEN_FULL_BAND = 8.0;
    /** Multiplier for a target without line of sight. */
    public static final double UNSEEN_FACTOR = 0.65;

    @Override
    public GoalType type() {
        return GoalType.PURSUIT;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget()) return 0.0;
        GoalContext.TargetFacts target = context.target();
        if (target.distance() <= MIN_DISTANCE) return 0.0;

        boolean remembered = !target.visible() && target.distance() > UNSEEN_FULL_BAND;
        double band = remembered
            ? 1.0
            : UtilityCurve.trapezoid(target.distance(), BAND_A, BAND_B, BAND_C, BAND_D);
        double awareness = target.visible() ? 1.0 : UNSEEN_FACTOR;

        return UtilityCurve.clamp01(band * awareness);
    }
}
