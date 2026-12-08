package com.frameflags.unstablepvppractice.primebot.perception.filter;

import net.minecraft.util.math.Vec3d;

/**
 * Detects sudden discontinuous state transitions (teleportation, Ender Pearls, respawns,
 * dimension changes, or extreme knockback) that violate continuous kinematic assumptions.
 *
 * <p>When a discontinuity is detected, state estimators must be reinitialized rather than
 * attempting to interpolate across unrelated coordinates.
 */
public final class DiscontinuityDetector {

    /** Default threshold: 4.0 blocks in 1 tick (equivalent to 80 m/s). */
    public static final double DEFAULT_DISPLACEMENT_THRESHOLD = 4.0;

    /** Maximum plausible survival velocity in blocks/tick before declaring an anomalous spike. */
    public static final double DEFAULT_MAX_VELOCITY = 10.0;

    private final double displacementThreshold;
    private final double maxVelocity;

    public DiscontinuityDetector() {
        this(DEFAULT_DISPLACEMENT_THRESHOLD, DEFAULT_MAX_VELOCITY);
    }

    public DiscontinuityDetector(double displacementThreshold, double maxVelocity) {
        this.displacementThreshold = displacementThreshold;
        this.maxVelocity = maxVelocity;
    }

    /**
     * Checks if a measured position transition constitutes a spatial discontinuity.
     *
     * @param previousPos previous known position (or predicted position)
     * @param newPos      new measured position
     * @return true if the distance jumped exceeds the threshold or values are anomalous
     */
    public boolean isDiscontinuous(Vec3d previousPos, Vec3d newPos) {
        if (previousPos == null || newPos == null) return true;

        if (Double.isNaN(newPos.x) || Double.isNaN(newPos.y) || Double.isNaN(newPos.z)
                || Double.isInfinite(newPos.x) || Double.isInfinite(newPos.y) || Double.isInfinite(newPos.z)) {
            return true;
        }

        double dx = newPos.x - previousPos.x;
        double dy = newPos.y - previousPos.y;
        double dz = newPos.z - previousPos.z;
        double distSq = dx * dx + dy * dy + dz * dz;

        return distSq > (displacementThreshold * displacementThreshold);
    }

    /**
     * Checks if a velocity measurement exceeds physical sanity bounds.
     */
    public boolean isVelocityAnomalous(Vec3d velocity) {
        if (velocity == null) return true;
        if (Double.isNaN(velocity.x) || Double.isNaN(velocity.y) || Double.isNaN(velocity.z)
                || Double.isInfinite(velocity.x) || Double.isInfinite(velocity.y) || Double.isInfinite(velocity.z)) {
            return true;
        }
        return velocity.lengthSquared() > (maxVelocity * maxVelocity);
    }

    public double getDisplacementThreshold() {
        return displacementThreshold;
    }

    public double getMaxVelocity() {
        return maxVelocity;
    }
}
