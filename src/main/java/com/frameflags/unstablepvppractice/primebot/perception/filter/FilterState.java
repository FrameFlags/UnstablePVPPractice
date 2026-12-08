package com.frameflags.unstablepvppractice.primebot.perception.filter;

import net.minecraft.util.math.Vec3d;

/**
 * Immutable state snapshot emitted by a {@link StateEstimator}.
 *
 * @param position         estimated filtered 3D position
 * @param velocity         estimated filtered 3D velocity (blocks/tick)
 * @param positionVariance current estimation variance for position (lower = higher confidence)
 * @param velocityVariance current estimation variance for velocity
 * @param lastUpdateTick   server tick of the most recent measurement update
 * @param valid            true if the estimator has converged and holds non-NaN valid values
 */
public record FilterState(
        Vec3d position,
        Vec3d velocity,
        double positionVariance,
        double velocityVariance,
        long lastUpdateTick,
        boolean valid
) {
    public static final FilterState UNINITIALIZED = new FilterState(
            Vec3d.ZERO, Vec3d.ZERO, Double.MAX_VALUE, Double.MAX_VALUE, 0L, false);
}
