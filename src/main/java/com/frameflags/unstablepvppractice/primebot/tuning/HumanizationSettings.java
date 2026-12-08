package com.frameflags.unstablepvppractice.primebot.tuning;

/**
 * Execution-level imperfection for one bot profile.
 *
 * <p>Kept separate from {@code PlaystyleProfile}: playstyle decides what the
 * bot wants to do, humanization decides how cleanly it executes. A profile can
 * therefore keep the duelist goal weights while making only the hands slower.
 *
 * <p>All values are bounded so a hand-written datapack cannot turn a bot into
 * a frozen statue or a 360-degree spinner. The exact bounds are the parser's
 * contract and are mirrored in {@code docs/tuning.md}.
 *
 * @param aimErrorDegrees   maximum uniform yaw/pitch aim error, degrees
 * @param reactionDelayTicks ticks a newly acquired target is not attacked
 * @param missChance        independent chance to turn a committed swing into a whiff
 * @param cadenceJitter     maximum uniform jitter on each swing threshold
 * @param knockbackDelayTicks ticks to hold an inbound velocity packet before
 *                          applying it, standing in for a client's ping;
 *                          {@code 0} keeps the existing immediate behaviour
 */
public record HumanizationSettings(double aimErrorDegrees,
                                   int reactionDelayTicks,
                                   double missChance,
                                   double cadenceJitter,
                                   int knockbackDelayTicks) {

    public static final double MAX_AIM_ERROR_DEGREES = 45.0;
    public static final int MAX_REACTION_DELAY_TICKS = 200;
    public static final double MAX_CADENCE_JITTER = 0.5;
    public static final int MAX_KNOCKBACK_DELAY_TICKS = 10;

    /** Profiles written before the ping setting keep immediate knockback. */
    public HumanizationSettings(double aimErrorDegrees,
                                int reactionDelayTicks,
                                double missChance,
                                double cadenceJitter) {
        this(aimErrorDegrees, reactionDelayTicks, missChance, cadenceJitter, 0);
    }

    /** No aim drift, no hesitation, no whiffs, exact Phase 6/7 cadence. */
    public static final HumanizationSettings PERFECT =
            new HumanizationSettings(0.0, 0, 0.0, 0.0, 0);

    public HumanizationSettings {
        if (!Double.isFinite(aimErrorDegrees)
                || aimErrorDegrees < 0.0
                || aimErrorDegrees > MAX_AIM_ERROR_DEGREES) {
            throw new IllegalArgumentException(
                    "aimErrorDegrees must be within [0, " + MAX_AIM_ERROR_DEGREES + "]: " + aimErrorDegrees);
        }
        if (reactionDelayTicks < 0 || reactionDelayTicks > MAX_REACTION_DELAY_TICKS) {
            throw new IllegalArgumentException(
                    "reactionDelayTicks must be within [0, " + MAX_REACTION_DELAY_TICKS + "]: " + reactionDelayTicks);
        }
        if (!Double.isFinite(missChance) || missChance < 0.0 || missChance > 1.0) {
            throw new IllegalArgumentException("missChance must be within [0, 1]: " + missChance);
        }
        if (!Double.isFinite(cadenceJitter) || cadenceJitter < 0.0 || cadenceJitter > MAX_CADENCE_JITTER) {
            throw new IllegalArgumentException(
                    "cadenceJitter must be within [0, " + MAX_CADENCE_JITTER + "]: " + cadenceJitter);
        }
        if (knockbackDelayTicks < 0 || knockbackDelayTicks > MAX_KNOCKBACK_DELAY_TICKS) {
            throw new IllegalArgumentException(
                    "knockbackDelayTicks must be within [0, " + MAX_KNOCKBACK_DELAY_TICKS
                            + "]: " + knockbackDelayTicks);
        }
    }

    public static HumanizationSettings perfect() {
        return PERFECT;
    }

    /** True when every execution modifier is inert. */
    public boolean isPerfect() {
        return aimErrorDegrees == 0.0
                && reactionDelayTicks == 0
                && missChance == 0.0
                && cadenceJitter == 0.0
                && knockbackDelayTicks == 0;
    }

    /** One-line summary for command output and logs. */
    public String describe() {
        return String.format(
                "aim=%.2fdeg reaction=%dt miss=%.2f jitter=%.2f kbDelay=%dt",
                aimErrorDegrees, reactionDelayTicks, missChance, cadenceJitter, knockbackDelayTicks);
    }
}
