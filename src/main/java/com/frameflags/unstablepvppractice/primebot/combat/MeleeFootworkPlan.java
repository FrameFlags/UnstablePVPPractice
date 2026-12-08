package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Immutable output of the footwork solver.
 *
 * <p>{@code forward} and {@code strafe} replace the movement intent the rhythm
 * plan alone would have produced. {@code jump} is a combo-break request and
 * shares the controller's jump cooldown. The three flags are diagnostic: they
 * record why the inputs changed, not extra actions.
 *
 * @param forward    forward movement input, {@code [-1, 1]}
 * @param strafe     sideways input, positive is left (Minecraft convention)
 * @param jump       request a combo-break jump
 * @param comboBreak a hurt marker inside range produced the retreat
 * @param wallGuard  a wall flipped or stopped the requested movement
 * @param circling   the orbit rule produced the strafe
 */
public record MeleeFootworkPlan(
    float forward,
    float strafe,
    boolean jump,
    boolean comboBreak,
    boolean wallGuard,
    boolean circling
) {
    /** Do-nothing plan used when there is no target or the controller is idle. */
    public static final MeleeFootworkPlan IDLE =
        new MeleeFootworkPlan(0.0f, 0.0f, false, false, false, false);
}
