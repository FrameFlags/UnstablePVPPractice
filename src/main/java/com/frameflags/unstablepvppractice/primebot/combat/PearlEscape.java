package com.frameflags.unstablepvppractice.primebot.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * Retreat geometry for a panic pearl.
 *
 * <p>The offensive throw aims at the enemy; an escape throw aims at the ground
 * behind the bot. This class only produces the candidate aim points in
 * preference order - farthest from the threat first, straight away before the
 * fan - and the controller rejects the ones whose landing is unsafe against
 * the live world. Keeping the geometry pure means the fan and the distances
 * are testable without a server.
 */
public final class PearlEscape {

    /** Distances from the thrower, farthest first: panic pearls buy space. */
    public static final double[] DISTANCES = {18.0, 14.0, 10.0};
    /** Fan around the straight-away direction, in degrees. */
    public static final float[] FAN_DEGREES = {0.0f, 25.0f, -25.0f, 50.0f, -50.0f};
    /** Aim point height below the eye: roughly the destination's chest. */
    public static final double AIM_DROP = 1.0;

    private PearlEscape() {}

    /**
     * A point the escape pearl should pass through.
     *
     * @param point             world-space aim point
     * @param distanceFromThreat horizontal distance from the threat's centre
     */
    public record Candidate(PearlTrajectory.Vec3 point, double distanceFromThreat) {}

    /**
     * Candidate aim points, farthest from the threat first.
     *
     * <p>All points sit {@link #AIM_DROP} blocks below the thrower's eye, so a
     * level throw lands on the same terrain shelf. A threat directly above or
     * below the bot has no horizontal direction; the caller gets an empty list
     * and keeps the clutch behavior instead of throwing into its own feet.
     *
     * @param eye          the thrower's eye position
     * @param threatCenter the threat's body centre
     */
    public static List<Candidate> candidates(PearlTrajectory.Vec3 eye,
                                             PearlTrajectory.Vec3 threatCenter) {
        if (eye == null || threatCenter == null) {
            return List.of();
        }
        double dx = eye.x() - threatCenter.x();
        double dz = eye.z() - threatCenter.z();
        double length = Math.hypot(dx, dz);
        if (length < 1.0e-6) {
            return List.of();
        }
        double awayX = dx / length;
        double awayZ = dz / length;
        double aimY = eye.y() - AIM_DROP;

        List<Candidate> candidates = new ArrayList<>(DISTANCES.length * FAN_DEGREES.length);
        for (double distance : DISTANCES) {
            for (float fan : FAN_DEGREES) {
                double radians = Math.toRadians(fan);
                double cos = Math.cos(radians);
                double sin = Math.sin(radians);
                double dirX = awayX * cos - awayZ * sin;
                double dirZ = awayX * sin + awayZ * cos;
                double x = eye.x() + dirX * distance;
                double z = eye.z() + dirZ * distance;
                double threatDistance = Math.hypot(x - threatCenter.x(), z - threatCenter.z());
                candidates.add(new Candidate(
                        new PearlTrajectory.Vec3(x, aimY, z), threatDistance));
            }
        }
        // Farthest from the threat first; the sort is stable, so equal
        // distances keep the straight-away-before-fan order.
        candidates.sort((left, right) ->
                Double.compare(right.distanceFromThreat(), left.distanceFromThreat()));
        return List.copyOf(candidates);
    }
}
