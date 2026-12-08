package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure ender-pearl aim and flight model.
 *
 * <p>The throw pitch is solved from the ballistic arc instead of being a fixed
 * constant. A pearl launched at a fixed -22 degrees climbs far past the whole
 * 12-36 block band, so every offensive throw overshot the target. The solver
 * scans pitch, simulates the vanilla arc and keeps the angle whose path passes
 * closest to the aim point. Yaw follows the lead point.
 *
 * <p>The flight model mirrors the vanilla projectile: position advances by the
 * velocity, drag multiplies the velocity by 0.99, then gravity subtracts 0.03
 * from Y. Vanilla adds the thrower's horizontal velocity to the launch, so the
 * solver accepts it too. Collision and chunk loading are deliberately not
 * modelled; this is an aim calculator, not a physics clone.
 *
 * <p>All types are local records, so the class stays usable from unit tests
 * without {@code Bootstrap}.
 */
public final class PearlTrajectory {

    /** Vanilla pearl drag per tick. */
    public static final double DRAG = 0.99;
    /** Vanilla pearl gravity per tick, after drag. */
    public static final double GRAVITY = 0.03;
    /** Vanilla throw speed, blocks per tick. */
    public static final double SPEED = 1.5;
    /** Research minimum lead distance. */
    public static final double MIN_LEAD = 0.08;
    /** Research maximum lead distance. */
    public static final double MAX_LEAD = 6.0;
    /** Research maximum useful flight time. */
    public static final int MAX_FLIGHT_TICKS = 60;
    /** Fallback pitch when there is no horizontal direction to solve. */
    public static final float THROW_PITCH = -22.0f;
    /** Vanilla spawns the pearl 0.1 blocks below the eye. */
    public static final double SPAWN_OFFSET = 0.1;
    /** A pearl inside this miss distance is a hit against a player hitbox. */
    public static final double HIT_RADIUS = 0.35;

    private static final float MIN_SOLVE_PITCH = -89.0f;
    private static final float MAX_SOLVE_PITCH = 60.0f;
    private static final float COARSE_STEP = 1.0f;
    private static final float FINE_STEP = 0.1f;
    private static final double GOOD_ENOUGH = 0.05;

    private PearlTrajectory() {}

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
     * Throw solution.
     *
     * @param yaw          normalized yaw in degrees
     * @param pitch        solved pitch in degrees
     * @param leadPoint    world point the throw aims at
     * @param flightTicks  simulated ticks to closest approach
     * @param missDistance simulated distance from the pearl to the aim point
     */
    public record Aim(float yaw, float pitch, Vec3 leadPoint, int flightTicks, double missDistance) {}

    /** Straight-line flight endpoint after the simulated ticks. */
    public record Landing(Vec3 point, double velocityY, int ticks) {}

    /**
     * Computes the lead point, yaw and pitch for a target moving at
     * {@code targetVelocity} blocks per tick.
     *
     * <p>The lead is clamped to the research's 0.08..6 block window. A target
     * that is barely moving gets a tiny lead instead of a zero vector, which
     * keeps the yaw stable at very short flight times.
     *
     * @param throwerVelocity the thrower's own velocity in blocks per tick;
     *                        vanilla adds it to the launch, so ignoring it makes
     *                        a moving bot miss by several blocks
     */
    public static Aim aimAt(Vec3 eye, Vec3 targetFeet, double targetHeight,
                            Vec3 targetVelocity, Vec3 throwerVelocity) {
        if (eye == null) eye = new Vec3(0, 0, 0);
        if (targetFeet == null) targetFeet = eye;
        if (targetVelocity == null) targetVelocity = new Vec3(0, 0, 0);
        if (throwerVelocity == null) throwerVelocity = new Vec3(0, 0, 0);
        double height = Math.max(0.0, targetHeight);

        Vec3 origin = eye.subtract(new Vec3(0, SPAWN_OFFSET, 0));
        Vec3 center = new Vec3(targetFeet.x, targetFeet.y + height * 0.5, targetFeet.z);
        double horizontal = Math.hypot(center.x() - eye.x(), center.z() - eye.z());
        if (horizontal < 0.5) {
            // No direction to solve; keep the legacy fallback for degenerate
            // or zero-distance inputs.
            return new Aim(0.0f, THROW_PITCH, center, 1, center.distanceTo(origin));
        }

        int flightTicks = flightEstimate(eye.distanceTo(center));
        Vec3 leadPoint = center;
        Vec3 lead = new Vec3(0, 0, 0);
        float yaw = 0.0f;
        float pitch = THROW_PITCH;
        double miss = Double.MAX_VALUE;

        // Lead and flight time depend on each other; three passes converge
        // inside a tenth of a block at the 12-36 block band.
        for (int pass = 0; pass < 3; pass++) {
            lead = clampedLead(targetVelocity.scale(flightTicks));
            leadPoint = center.add(lead);
            Vec3 horizontalDirection = leadPoint.subtract(eye);
            yaw = normalizeYaw((float) Math.toDegrees(
                    Math.atan2(-horizontalDirection.x(), horizontalDirection.z())));

            SolvedPitch projectile = solve(origin, yaw, leadPoint, throwerVelocity);
            pitch = projectile.pitch;
            flightTicks = projectile.ticks;
            miss = projectile.miss;
        }

        return new Aim(normalizeYaw(yaw), pitch, leadPoint, flightTicks, miss);
    }

    /** Convenience overload for a stationary thrower. */
    public static Aim aimAt(Vec3 eye, Vec3 targetFeet, double targetHeight,
                            Vec3 targetVelocity) {
        return aimAt(eye, targetFeet, targetHeight, targetVelocity, null);
    }

    /**
     * Simulates the pearl for {@link #MAX_FLIGHT_TICKS} ticks from the vanilla
     * spawn point (eye minus {@link #SPAWN_OFFSET}).
     */
    public static Landing simulate(Vec3 eye, float yaw, float pitch) {
        return simulate(eye, yaw, pitch, null);
    }

    /** Simulates the pearl with the thrower's velocity added to the launch. */
    public static Landing simulate(Vec3 eye, float yaw, float pitch, Vec3 throwerVelocity) {
        if (eye == null) eye = new Vec3(0, 0, 0);
        if (throwerVelocity == null) throwerVelocity = new Vec3(0, 0, 0);
        Vec3 origin = eye.subtract(new Vec3(0, SPAWN_OFFSET, 0));
        Vec3 velocity = launchVelocity(yaw, pitch, throwerVelocity);
        Vec3 position = origin;
        for (int tick = 1; tick <= MAX_FLIGHT_TICKS; tick++) {
            position = position.add(velocity);
            velocity = new Vec3(
                    velocity.x * DRAG,
                    velocity.y * DRAG - GRAVITY,
                    velocity.z * DRAG);
        }
        return new Landing(position, velocity.y, MAX_FLIGHT_TICKS);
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

    /**
     * Vanilla adds the thrower's velocity to the launch, but only the
     * horizontal part while the thrower is grounded. The controller throws
     * from the ground, so the vertical component is ignored here too.
     */
    private static Vec3 launchVelocity(float yaw, float pitch, Vec3 throwerVelocity) {
        Vec3 velocity = direction(yaw, pitch).scale(SPEED);
        return new Vec3(
                velocity.x() + throwerVelocity.x(),
                velocity.y(),
                velocity.z() + throwerVelocity.z());
    }

    private static int flightEstimate(double distance) {
        return (int) Math.max(1.0,
                Math.min(MAX_FLIGHT_TICKS, Math.round(distance / SPEED)));
    }

    private static Vec3 clampedLead(Vec3 lead) {
        double leadLength = lead.length();
        if (leadLength > MAX_LEAD) {
            return lead.scale(MAX_LEAD / leadLength);
        }
        if (leadLength > 0.0 && leadLength < MIN_LEAD) {
            return lead.normalize().scale(MIN_LEAD);
        }
        return lead;
    }

    /**
     * Scans pitch for the arc whose path passes closest to {@code aimPoint}.
     * A coarse pass finds the region, a fine pass pins the angle.
     */
    private static SolvedPitch solve(Vec3 origin, float yaw, Vec3 aimPoint,
                                     Vec3 throwerVelocity) {
        SolvedPitch best = null;
        for (float pitch = MIN_SOLVE_PITCH; pitch <= MAX_SOLVE_PITCH; pitch += COARSE_STEP) {
            SolvedPitch candidate = closest(origin, yaw, pitch, aimPoint, throwerVelocity);
            if (best == null || candidate.betterThan(best)) {
                best = candidate;
            }
            if (best.miss <= GOOD_ENOUGH) {
                break;
            }
        }
        if (best == null) {
            return new SolvedPitch(THROW_PITCH, MAX_FLIGHT_TICKS, Double.MAX_VALUE);
        }

        float center = best.pitch;
        for (float pitch = Math.max(MIN_SOLVE_PITCH, center - COARSE_STEP);
             pitch <= Math.min(MAX_SOLVE_PITCH, center + COARSE_STEP);
             pitch += FINE_STEP) {
            SolvedPitch candidate = closest(origin, yaw, pitch, aimPoint, throwerVelocity);
            if (candidate.betterThan(best)) {
                best = candidate;
            }
        }
        return best;
    }

    private static SolvedPitch closest(Vec3 origin, float yaw, float pitch,
                                       Vec3 aimPoint, Vec3 throwerVelocity) {
        Vec3 velocity = launchVelocity(yaw, pitch, throwerVelocity);
        Vec3 position = origin;
        double bestMiss = Double.MAX_VALUE;
        int bestTick = MAX_FLIGHT_TICKS;
        for (int tick = 1; tick <= MAX_FLIGHT_TICKS; tick++) {
            Vec3 previous = position;
            position = position.add(velocity);
            double miss = segmentDistance(aimPoint, previous, position);
            if (miss < bestMiss) {
                bestMiss = miss;
                bestTick = tick;
            }
            velocity = new Vec3(
                    velocity.x * DRAG,
                    velocity.y * DRAG - GRAVITY,
                    velocity.z * DRAG);
        }
        return new SolvedPitch(pitch, bestTick, bestMiss);
    }

    private static double segmentDistance(Vec3 point, Vec3 start, Vec3 end) {
        Vec3 segment = end.subtract(start);
        double lengthSq = segment.x() * segment.x()
                + segment.y() * segment.y()
                + segment.z() * segment.z();
        if (lengthSq < 1.0e-12) {
            return point.distanceTo(start);
        }
        double t = ((point.x() - start.x()) * segment.x()
                + (point.y() - start.y()) * segment.y()
                + (point.z() - start.z()) * segment.z()) / lengthSq;
        t = Math.max(0.0, Math.min(1.0, t));
        return point.distanceTo(start.add(segment.scale(t)));
    }

    private record SolvedPitch(float pitch, int ticks, double miss) {
        /**
         * Prefer a meaningfully better miss, otherwise the shorter flight.
         * Without the tolerance a lobbed arc that grazes the same point on the
         * way down can replace the flat throw, which is easier to dodge.
         */
        boolean betterThan(SolvedPitch other) {
            if (miss < other.miss - 0.01) return true;
            return Math.abs(miss - other.miss) <= 0.01 && ticks < other.ticks;
        }
    }
}
