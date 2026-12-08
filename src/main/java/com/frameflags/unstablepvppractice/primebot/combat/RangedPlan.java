package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * One tick of ranged execution intent.
 *
 * <p>{@code draw} starts an item use, {@code release} runs the item's release
 * path (which is what actually fires a bow), {@code fire} uses a charged
 * crossbow, and {@code clearUse} aborts a draw without firing. Movement is
 * zero while the item is in use: a stable platform is cheaper than modelling
 * shooter velocity, and vanilla arrows do not inherit it.
 *
 * @param forward    forward movement input, {@code [-1, 1]}
 * @param draw       start holding the ranged weapon
 * @param release    release the use, firing a bow
 * @param fire       use a charged crossbow
 * @param clearUse   abort the current use without firing
 * @param reposition the forward input is a band correction, not a hold
 */
public record RangedPlan(
    float forward,
    boolean draw,
    boolean release,
    boolean fire,
    boolean clearUse,
    boolean reposition
) {

    /** Nothing to do this tick. */
    public static final RangedPlan IDLE = new RangedPlan(0.0f, false, false, false, false, false);

    /** Abort a stale draw. */
    public static final RangedPlan CANCEL = new RangedPlan(0.0f, false, false, false, true, false);

    /** Start holding the ranged weapon. */
    public static final RangedPlan DRAW = new RangedPlan(0.0f, true, false, false, false, false);

    /** Release a fully drawn bow or loaded crossbow. */
    public static final RangedPlan RELEASE = new RangedPlan(0.0f, false, true, false, false, false);

    /** Fire a charged crossbow. */
    public static final RangedPlan FIRE = new RangedPlan(0.0f, false, false, true, false, false);
}
