package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Engine constants for bow and crossbow execution.
 *
 * <p>Verified against the 1.21.11 bytecode rather than from memory:
 * {@code BowItem.onStoppedUsing} clamps {@code useTicks / 20} to {@code [0, 1]}
 * and sets the arrow speed to {@code pullProgress * 3.0};
 * {@code CrossbowItem.usageTick} loads at
 * {@code useTicks >= getPullTime} (default {@code floor(1.25 * 20) = 25}) and
 * {@code shootAll} fires at speed {@code 3.15}; arrows apply drag {@code 0.99}
 * and then gravity {@code 0.05}.
 */
public final class RangedRhythm {

    private RangedRhythm() {}

    // ── Distance band ───────────────────────────────────────────────────

    /** Below this the bot backpedals: a bow is worse than a sword inside it. */
    public static final double BAND_NEAR = 7.0;

    /** Above this the bot advances: arrows lose too much speed past it. */
    public static final double BAND_FAR = 16.0;

    /** Backpedal input while the target is inside the near edge. */
    public static final float BACKPEDAL_INPUT = -1.0f;

    /** Advance input while the target is beyond the far edge. */
    public static final float ADVANCE_INPUT = 1.0f;

    // ── Draw timing ─────────────────────────────────────────────────────

    /** Ticks for a full bow draw; {@code pullProgress} reaches 1.0 here. */
    public static final int BOW_DRAW_TICKS = 20;

    /** Vanilla crossbow pull time when no Quick Charge is present. */
    public static final int DEFAULT_PULL_TICKS = 25;

    // ── Aim ─────────────────────────────────────────────────────────────

    /**
     * Minimum look alignment before a shot is released. 0.999 is about
     * 2.6 degrees: releasing earlier throws the arrow along the old look
     * vector while the rotation actuator is still converging.
     */
    public static final double AIM_DOT = 0.999;

    // ── Ballistics ──────────────────────────────────────────────────────

    /** Full-draw arrow speed, blocks per tick. */
    public static final double ARROW_SPEED = 3.0;

    /** Crossbow bolt speed, blocks per tick. */
    public static final double CROSSBOW_SPEED = 3.15;

    /** Vanilla arrow drag per tick. */
    public static final double ARROW_DRAG = 0.99;

    /** Vanilla arrow gravity per tick, applied after drag. */
    public static final double ARROW_GRAVITY = 0.05;

    /** Longest flight time the lead solver considers. */
    public static final int MAX_FLIGHT_TICKS = 100;
}
