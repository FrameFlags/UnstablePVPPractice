package com.frameflags.unstablepvppractice.primebot.perception.filter;

import net.minecraft.util.math.Vec3d;

/**
 * Common contract for temporal state estimators filtering 3D position and velocity.
 */
public interface StateEstimator {

    /**
     * Re-initializes or resets the estimator to a known ground-truth state.
     */
    void reset(Vec3d initialPosition, Vec3d initialVelocity, long tick);

    /**
     * Time-propagation / prediction step advancing the internal state by {@code dt} ticks.
     */
    void predict(double dt);

    /**
     * Measurement update step incorporating a new observed position.
     */
    void update(Vec3d measuredPosition, long tick);

    /**
     * Returns the current filtered state snapshot.
     */
    FilterState getState();

    /**
     * Returns true if this estimator has received at least one initialization measurement.
     */
    boolean isInitialized();
}
