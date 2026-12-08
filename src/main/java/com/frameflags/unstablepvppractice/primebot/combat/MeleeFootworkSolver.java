package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * The melee footwork solver: one pure function from
 * {@link MeleeFootworkFacts} to a {@link MeleeFootworkPlan}.
 *
 * <p>It composes with {@link MeleeRhythmSolver} rather than replacing it: the
 * rhythm plan owns swing timing, W-tap and spacing, and this solver only
 * changes the sideways lane and the retreat.
 *
 * <ol>
 *   <li>combo break: a hurt marker inside {@code 3.0} retreats, strafes out of
 *       the swing line and jumps when grounded under open sky,</li>
 *   <li>orbit: inside the {@code 1.8}-{@code 2.7} leash band the bot circles,
 *       flipping direction every {@code 20} engaged ticks. The orbit also runs
 *       in the air: a jump-reset must not switch the strafe off for its whole
 *       descent, and vanilla air control is real movement. A blocking target
 *       is not orbited: the guard break needs a stable line, and strafing
 *       disturbs the defender's guard-drop timing,</li>
 *   <li>wall guard: a blocked side flips the strafe, two blocked sides cancel
 *       it, and a wall behind cancels the retreat.</li>
 * </ol>
 */
public final class MeleeFootworkSolver {

    private MeleeFootworkSolver() {}

    public static MeleeFootworkPlan solve(MeleeFootworkFacts facts) {
        if (facts == null) return MeleeFootworkPlan.IDLE;

        float forward = facts.rhythmForward();
        float strafe = 0.0f;
        boolean jump = false;
        boolean comboBreak = false;
        boolean wallGuard = false;
        boolean circling = false;

        boolean left = ((facts.phaseTicks() / MeleeFootwork.STRAFE_PERIOD) & 1) == 0;

        if (facts.hurtTicks() > 0 && facts.distance() <= MeleeFootwork.COMBO_BREAK_RANGE) {
            comboBreak = true;
            forward = -MeleeFootwork.RETREAT_INPUT;
            strafe = left ? MeleeFootwork.COMBO_STRAFE : -MeleeFootwork.COMBO_STRAFE;
            jump = facts.onGround() && !facts.ceilingBlocked();
        } else if (!facts.targetBlocking()
                && facts.distance() >= MeleeFootwork.ORBIT_MIN
                && facts.distance() <= MeleeFootwork.ORBIT_MAX) {
            strafe = left ? MeleeFootwork.CIRCLE_INPUT : -MeleeFootwork.CIRCLE_INPUT;
            circling = true;
        }

        if (strafe != 0.0f) {
            if (facts.wallLeft() && facts.wallRight()) {
                strafe = 0.0f;
                wallGuard = true;
            } else if (facts.wallLeft() && strafe > 0.0f) {
                strafe = -strafe;
                wallGuard = true;
            } else if (facts.wallRight() && strafe < 0.0f) {
                strafe = -strafe;
                wallGuard = true;
            }
        }
        if (forward < 0.0f && facts.wallBehind()) {
            forward = 0.0f;
            wallGuard = true;
        }

        return new MeleeFootworkPlan(forward, strafe, jump, comboBreak, wallGuard, circling);
    }
}
