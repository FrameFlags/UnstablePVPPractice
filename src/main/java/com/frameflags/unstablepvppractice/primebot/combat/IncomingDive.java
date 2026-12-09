package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure predicate: is this target descending onto the bot from above?
 *
 * <p>Used to decide a defensive pearl. It is deliberately a short-horizon
 * geometric test, not a physics simulation: a target that is high above,
 * falling, close horizontally and closing on the bot is treated as an
 * incoming smash. A player who merely jumps down a block or two fails the
 * height gate, which is the false positive that matters.
 */
public final class IncomingDive {
    /** Vertical gap that separates a jump-down from a real dive. */
    public static final double MIN_HEIGHT_ADVANTAGE = 5.0;
    /** Downward speed (blocks/tick) below which the target is not falling hard. */
    public static final double MIN_DESCENT = 0.15;
    /** Horizontal range beyond which the bot can simply walk away. */
    public static final double MAX_HORIZONTAL = 10.0;
    /** Closing-speed tolerance so a strafing target still counts. */
    public static final double CLOSING_MARGIN = 0.02;
    /** Horizon, in ticks, of the landing prediction. */
    public static final int HORIZON_TICKS = 10;
    /** Predicted horizontal miss distance that still counts as a hit. */
    public static final double IMPACT_RADIUS = 4.0;

    private IncomingDive() {
    }

    public static boolean predicts(double selfX, double selfY, double selfZ,
                                   double targetX, double targetY, double targetZ,
                                   double velocityX, double velocityY, double velocityZ) {
        if (velocityY > -MIN_DESCENT) {
            return false;
        }
        if (targetY <= selfY + MIN_HEIGHT_ADVANTAGE) {
            return false;
        }
        double dx = selfX - targetX;
        double dz = selfZ - targetZ;
        double horizontal = Math.hypot(dx, dz);
        if (horizontal > MAX_HORIZONTAL) {
            return false;
        }
        if (horizontal < 1.0e-6) {
            return true;
        }
        double closing = (velocityX * dx + velocityZ * dz) / horizontal;
        if (closing < -CLOSING_MARGIN) {
            return false;
        }
        double predictedGap = Math.max(0.0, horizontal - closing * HORIZON_TICKS);
        return predictedGap <= IMPACT_RADIUS;
    }
}
