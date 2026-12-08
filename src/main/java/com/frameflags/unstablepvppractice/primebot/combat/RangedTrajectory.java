package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure arrow aim and flight model.
 *
 * <p>Arrows are simple projectiles in 1.21.11: each tick the position advances
 * by the velocity, then drag multiplies the velocity by {@code 0.99}, then
 * gravity subtracts {@code 0.05} from Y. This class solves the arc for that
 * model analytically instead of sampling pitches, so the answer is stable
 * regardless of the distance.
 *
 * <p>The solve is continuous in flight time even though the engine moves in
 * whole ticks: the horizontal crossing of the target plane usually falls
 * between two ticks, and the discrete simulation in {@link #simulate} is only
 * used to verify the aim, never to produce it.
 *
 * <p>All types are local records, so the class stays usable from unit tests
 * without {@code Bootstrap}.
 */
public final class RangedTrajectory {

    /** Elevation search bound. Past this the shot is a mortar, not a bow. */
    private static final double MAX_ELEVATION_DEGREES = 60.0;
    /** Coarse elevation scan step. */
    private static final double SCAN_STEP_DEGREES = 0.5;
    /** Bisection iterations after the scan brackets the root. */
    private static final int REFINE_ITERATIONS = 40;
    /** Below this the horizontal distance is treated as vertical. */
    private static final double MIN_HORIZONTAL = 1.0e-6;
    /** Vertical error that counts as already on target. */
    private static final double ON_TARGET = 0.01;

    private RangedTrajectory() {}

    /** Minimal immutable 3D vector. */
    public record Vec3(double x, double y, double z) {
        public Vec3 add(Vec3 other) {
            return new Vec3(x + other.x, y + other.y, z + other.z);
        }

        public Vec3 subtract(Vec3 other) {
            return new Vec3(x - other.x, y - other.y, z - other.z);
        }

        public Vec3 scale(double factor) {
            return new Vec3(x * factor, y * factor, z * factor);
        }

        public double length() {
            return Math.sqrt(x * x + y * y + z * z);
        }

        public Vec3 normalize() {
            double length = length();
            if (length < 1.0e-9) return new Vec3(0.0, 0.0, 0.0);
            return scale(1.0 / length);
        }

        public double distanceTo(Vec3 other) {
            return subtract(other).length();
        }
    }

    /**
     * Shot solution.
     *
     * @param yaw         normalized yaw in degrees
     * @param pitch       vanilla pitch in degrees, positive looks down
     * @param leadPoint   world point the shot is aimed through
     * @param flightTicks rounded ticks until the arrow crosses the target plane
     */
    public record Aim(float yaw, float pitch, Vec3 leadPoint, int flightTicks) {}

    /** Discrete flight endpoint after the simulated ticks. */
    public record Landing(Vec3 point, int ticks) {}

    private record Elevation(double radians, int ticks) {}

    /**
     * Computes the aim for a target moving at {@code targetVelocity} blocks per
     * tick.
     *
     * <p>One refinement pass: solve against the target centre, use that flight
     * time to offset the lead point, then solve again. A second pass is not
     * worth it; target acceleration is not modelled anyway.
     *
     * @param eye            shooter eye position
     * @param targetFeet     target feet position
     * @param targetHeight   target height in blocks
     * @param targetVelocity target velocity in blocks per tick
     * @param speed          projectile speed in blocks per tick
     */
    public static Aim aimAt(Vec3 eye, Vec3 targetFeet, double targetHeight, Vec3 targetVelocity, double speed) {
        if (eye == null) eye = new Vec3(0.0, 0.0, 0.0);
        if (targetFeet == null) targetFeet = eye;
        if (targetVelocity == null) targetVelocity = new Vec3(0.0, 0.0, 0.0);
        double velocity = Math.max(0.1, speed);
        double height = Math.max(0.0, targetHeight);

        Vec3 center = new Vec3(targetFeet.x(), targetFeet.y() + height * 0.5, targetFeet.z());
        Aim first = solve(eye, center, velocity);
        if (first == null) return straight(eye, center);

        Vec3 leadPoint = center.add(targetVelocity.scale(first.flightTicks()));
        Aim second = solve(eye, leadPoint, velocity);
        return second == null ? first : second;
    }

    /**
     * Simulates the vanilla arrow for {@code ticks} ticks.
     *
     * <p>Move, drag, gravity: the same order as
     * {@code PersistentProjectileEntity.tick}. Used by tests and diagnostics.
     */
    public static Landing simulate(Vec3 origin, float yaw, float pitch, double speed, int ticks) {
        if (origin == null) origin = new Vec3(0.0, 0.0, 0.0);
        int limit = Math.max(0, Math.min(RangedRhythm.MAX_FLIGHT_TICKS, ticks));
        Vec3 velocity = direction(yaw, pitch).scale(Math.max(0.1, speed));
        Vec3 position = origin;
        for (int tick = 0; tick < limit; tick++) {
            position = position.add(velocity);
            velocity = new Vec3(
                    velocity.x() * RangedRhythm.ARROW_DRAG,
                    velocity.y() * RangedRhythm.ARROW_DRAG - RangedRhythm.ARROW_GRAVITY,
                    velocity.z() * RangedRhythm.ARROW_DRAG);
        }
        return new Landing(position, limit);
    }

    /** Vanilla look vector for a yaw/pitch pair, normalized. */
    public static Vec3 direction(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRadians);
        return new Vec3(
                -Math.sin(yawRadians) * cosPitch,
                -Math.sin(pitchRadians),
                Math.cos(yawRadians) * cosPitch).normalize();
    }

    /** Normalizes a yaw into {@code [-180, 180)}. */
    public static float normalizeYaw(float yaw) {
        float wrapped = yaw % 360.0f;
        if (wrapped >= 180.0f) wrapped -= 360.0f;
        if (wrapped < -180.0f) wrapped += 360.0f;
        return wrapped;
    }

    private static Aim solve(Vec3 eye, Vec3 point, double speed) {
        double dx = point.x() - eye.x();
        double dz = point.z() - eye.z();
        double horizontal = Math.hypot(dx, dz);
        double deltaY = point.y() - eye.y();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        if (horizontal < MIN_HORIZONTAL) {
            float pitch = deltaY >= 0.0 ? -90.0f : 90.0f;
            return new Aim(normalizeYaw(yaw), pitch, point, 1);
        }
        Elevation elevation = solveElevation(horizontal, deltaY, speed);
        if (elevation == null) return null;
        return new Aim(
                normalizeYaw(yaw),
                (float) -Math.toDegrees(elevation.radians()),
                point,
                elevation.ticks());
    }

    private static Aim straight(Vec3 eye, Vec3 point) {
        Vec3 delta = point.subtract(eye);
        double horizontal = Math.hypot(delta.x(), delta.z());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x(), delta.z()));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y(), Math.max(MIN_HORIZONTAL, horizontal)));
        return new Aim(normalizeYaw(yaw), pitch, point, RangedRhythm.MAX_FLIGHT_TICKS);
    }

    /**
     * Finds the low-arc elevation that puts the arrow through
     * {@code (horizontal, deltaY)}.
     *
     * <p>The vertical offset at the crossing is monotonic in elevation near the
     * low arc, so a coarse scan plus bisection is enough. Returns {@code null}
     * when the target is beyond the projectile's maximum horizontal range or
     * needs a mortar angle past {@link #MAX_ELEVATION_DEGREES}.
     */
    private static Elevation solveElevation(double horizontal, double deltaY, double speed) {
        double atZero = verticalAtCrossing(0.0, horizontal, speed);
        if (Double.isNaN(atZero)) return null;
        if (Math.abs(atZero - deltaY) < ON_TARGET) {
            return new Elevation(0.0, flightTicks(0.0, horizontal, speed));
        }
        double direction = deltaY > atZero ? 1.0 : -1.0;
        return scan(horizontal, deltaY, speed, direction);
    }

    private static Elevation scan(double horizontal, double deltaY, double speed, double direction) {
        double step = Math.toRadians(SCAN_STEP_DEGREES) * direction;
        double limit = Math.toRadians(MAX_ELEVATION_DEGREES);
        double previousElevation = 0.0;
        double previousError = verticalAtCrossing(previousElevation, horizontal, speed) - deltaY;

        for (double elevation = step; Math.abs(elevation) <= limit; elevation += step) {
            double value = verticalAtCrossing(elevation, horizontal, speed);
            if (Double.isNaN(value)) return null;
            double error = value - deltaY;
            if ((previousError < 0.0) != (error < 0.0)) {
                double refined = bisect(horizontal, deltaY, speed, previousElevation, previousError, elevation);
                return new Elevation(refined, flightTicks(refined, horizontal, speed));
            }
            previousElevation = elevation;
            previousError = error;
        }
        return null;
    }

    private static double bisect(double horizontal, double deltaY, double speed,
                                 double low, double lowError, double high) {
        double lowBound = low;
        double highBound = high;
        boolean lowNegative = lowError < 0.0;
        for (int i = 0; i < REFINE_ITERATIONS; i++) {
            double mid = (lowBound + highBound) * 0.5;
            double midError = verticalAtCrossing(mid, horizontal, speed) - deltaY;
            if (Double.isNaN(midError)) break;
            if ((midError < 0.0) == lowNegative) {
                lowBound = mid;
            } else {
                highBound = mid;
            }
        }
        return (lowBound + highBound) * 0.5;
    }

    /**
     * Vertical displacement at the tick where the arrow crosses the target's
     * horizontal distance, for a shot fired at {@code elevation}.
     *
     * <p>From the drag model: horizontal reach after {@code T} ticks is
     * {@code speed * cos(elevation) * S(T)}, where
     * {@code S(T) = (1 - d^T) / (1 - d)}. Solving for {@code T} gives the
     * crossing tick; the vertical displacement there is
     * {@code speed * sin(elevation) * S(T) - g * B(T)}.
     */
    private static double verticalAtCrossing(double elevation, double horizontal, double speed) {
        double cos = Math.cos(elevation);
        if (cos <= 1.0e-9) return Double.NaN;
        double ticks = crossingTicks(elevation, horizontal, speed);
        if (Double.isNaN(ticks)) return Double.NaN;
        double drag = RangedRhythm.ARROW_DRAG;
        double s = (1.0 - Math.pow(drag, ticks)) / (1.0 - drag);
        double b = (ticks - 1.0 - drag * (1.0 - Math.pow(drag, ticks - 1.0)) / (1.0 - drag))
                / (1.0 - drag);
        return speed * Math.sin(elevation) * s - RangedRhythm.ARROW_GRAVITY * b;
    }

    private static int flightTicks(double elevation, double horizontal, double speed) {
        double ticks = crossingTicks(elevation, horizontal, speed);
        if (Double.isNaN(ticks)) return RangedRhythm.MAX_FLIGHT_TICKS;
        return (int) Math.max(1.0, Math.min(RangedRhythm.MAX_FLIGHT_TICKS, Math.round(ticks)));
    }

    private static double crossingTicks(double elevation, double horizontal, double speed) {
        double cos = Math.cos(elevation);
        if (cos <= 1.0e-9) return Double.NaN;
        double drag = RangedRhythm.ARROW_DRAG;
        double denominator = 1.0 - (1.0 - drag) * horizontal / (speed * cos);
        if (denominator <= 0.0 || denominator >= 1.0) return Double.NaN;
        double ticks = Math.log(denominator) / Math.log(drag);
        if (ticks <= 0.0 || ticks > RangedRhythm.MAX_FLIGHT_TICKS) return Double.NaN;
        return ticks;
    }
}
