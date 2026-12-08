package com.frameflags.unstablepvppractice.primebot.navigation;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

/**
 * Long-route pace: the two decisions a player makes without thinking while
 * closing ground — hold sprint, and hop again on every landing while the
 * ground ahead is straight.
 *
 * <p>Measured on the recorded human fights: sprint is held on 87-100% of
 * forward ticks from 3 to 24 blocks out and the player is airborne 66-75% of
 * the chase. The bot sprinted only on steps that required a jump, because the
 * old gate in {@code NavigationController} measured the next one-block
 * waypoint instead of the route that was left, and it never hopped at all.
 *
 * <p>The exchange band is deliberately walked. Sprint knockback pushes the
 * victim farther than the walk cycle was tuned around, and the extra distance
 * makes the next re-approach depend on centimetre-level spacing: two runs of
 * the same shipped duel landed 8 and 10 hits over the same 70 ticks. The
 * scenario pins encode the stable walk cadence, so the goals that own the
 * trade ({@code MELEE_ENGAGE}, {@code SHIELD_BREAK}) keep the old walk and
 * the pace belongs to routes that are actually closing ground.
 */
public final class ChasePace {

    /** Beyond this remaining distance the route is a chase, not a trade. */
    public static final double SPRINT_RANGE = 6.0;

    private ChasePace() {}

    /**
     * True when this goal's route is a chase. Null means no decision (a manual
     * route), which is a chase too.
     */
    public static boolean sprint(GoalType winner, double horizontalSquaredToGoal) {
        return winner != GoalType.MELEE_ENGAGE
                && winner != GoalType.SHIELD_BREAK
                && horizontalSquaredToGoal > SPRINT_RANGE * SPRINT_RANGE;
    }

    /**
     * A hop needs straight ground under it: jumping out of a step-up or a gap
     * changes the solver's timing, and hopping onto a drop step overshoots the
     * landing cell the route was planned around.
     */
    public static boolean hop(NavMove current, NavMove next, boolean onGround,
                              boolean inWater, boolean dive, int jumpCooldown) {
        return onGround
                && !inWater
                && !dive
                && jumpCooldown == 0
                && current.smoothable()
                && (next == null || next.smoothable());
    }
}
