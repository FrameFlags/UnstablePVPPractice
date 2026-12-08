package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Immutable output of the melee rhythm solver: the movement request plus the
 * one-shot intents for this tick.
 *
 * <p>The controller applies {@code forward}/{@code sprint} as the continuous
 * movement intent, turns {@code jump} into a one-shot jump request, and
 * enqueues an attack action when {@code attack} is set. {@code critExpected}
 * and {@code friendlySuppressed} are diagnostic: the first records that the
 * swing was timed to be a falling, non-sprinting critical hit; the second
 * records that a swing would have happened but the friendly-fire cone guard
 * blocked it.
 *
 * @param forward           forward movement input, {@code [-1, 1]}
 * @param sprint            whether sprint is requested this tick
 * @param jump              request a one-shot jump (jump-reset)
 * @param attack            execute a melee attack against the target
 * @param critExpected      the attack is a falling, non-sprinting swing
 * @param friendlySuppressed an attack was suppressed by the friendly-fire cone
 */
public record MeleePlan(
    float forward,
    boolean sprint,
    boolean jump,
    boolean attack,
    boolean critExpected,
    boolean friendlySuppressed
) {
    /** Do-nothing plan used when disengaged or without a valid target. */
    public static final MeleePlan IDLE = new MeleePlan(0.0f, false, false, false, false, false);
}
