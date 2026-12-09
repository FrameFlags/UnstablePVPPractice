package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure lead-aim solver for the wind charge.
 *
 * <p>The wind charge flies at a constant speed with no gravity, so the only
 * question is where the target will be when the charge arrives. The solver
 * iterates {@code t = distance / speed} a few times; each pass moves the aim
 * point along the target's constant velocity, which converges quickly at the
 * ranges a wind charge is useful.
 *
 * <p>Extracted from the LiquidBounce interception idea (ping-compensated
 * target forecast) as an independent implementation. It is not wired into a
 * tactic yet: no current PrimeBot path fires a wind charge at a target, and
 * the review's condition was to add one only when recordings show a
 * meaningful opportunity.
 */
public final class WindChargeLead {

    /** Wind charge travel speed in blocks per tick (gravity-free projectile). */
    public static final double WIND_CHARGE_SPEED = 1.5;

    private static final int ITERATIONS = 8;

    private WindChargeLead() {
    }

    /** Aim point and time of flight for one interception. */
    public record Aim(double x, double y, double z, double ticks) {
    }

    /**
     * Solves the intercept point for a target moving at constant velocity.
     *
     * @param speed projectile speed in blocks per tick; non-positive falls back
     *              to aiming at the target's current position
     */
    public static Aim solve(double selfX, double selfY, double selfZ,
                            double targetX, double targetY, double targetZ,
                            double targetVX, double targetVY, double targetVZ,
                            double speed) {
        if (speed <= 0.0 || Double.isNaN(speed)) {
            return new Aim(targetX, targetY, targetZ, 0.0);
        }
        double ticks = 0.0;
        for (int i = 0; i < ITERATIONS; i++) {
            double aimX = targetX + targetVX * ticks;
            double aimY = targetY + targetVY * ticks;
            double aimZ = targetZ + targetVZ * ticks;
            double dx = aimX - selfX;
            double dy = aimY - selfY;
            double dz = aimZ - selfZ;
            ticks = Math.sqrt(dx * dx + dy * dy + dz * dz) / speed;
        }
        return new Aim(targetX + targetVX * ticks,
                targetY + targetVY * ticks,
                targetZ + targetVZ * ticks,
                ticks);
    }
}
