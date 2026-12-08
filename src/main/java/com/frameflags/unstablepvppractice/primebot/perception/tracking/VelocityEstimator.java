package com.frameflags.unstablepvppractice.primebot.perception.tracking;

import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.perception.filter.FilterState;

/**
 * Synthesizes and compares multiple velocity signals (engine velocity, positional finite-difference,
 * and Kalman filtered estimates) to produce an authoritative, robust velocity vector.
 */
public final class VelocityEstimator {

    /** If position delta diverges from engine velocity by more than this threshold, delta is favored. */
    public static final double VELOCITY_DISCREPANCY_THRESHOLD = 0.5;

    public record VelocityReport(
            Vec3d authoritativeVelocity,
            Vec3d rawEngineVelocity,
            Vec3d deltaVelocity,
            Vec3d filteredVelocity,
            double confidence,
            boolean anomalousDivergence
    ) {}

    private VelocityEstimator() {}

    /**
     * Synthesizes an authoritative velocity estimate from multiple observational sources.
     *
     * @param rawEngineVelocity native {@code entity.getVelocity()}
     * @param previousPos       previous tick position
     * @param currentPos        current tick position
     * @param dt                ticks elapsed between positions (usually 1.0)
     * @param filterState       output of {@link com.frameflags.unstablepvppractice.primebot.perception.filter.KalmanFilter3D}
     * @return structured report with authoritative consensus velocity
     */
    public static VelocityReport estimate(
            Vec3d rawEngineVelocity,
            Vec3d previousPos,
            Vec3d currentPos,
            double dt,
            FilterState filterState) {

        Vec3d raw = rawEngineVelocity != null ? rawEngineVelocity : Vec3d.ZERO;

        Vec3d delta;
        boolean discontinuous = false;
        if (previousPos != null && currentPos != null && dt > 0.0) {
            Vec3d displacement = currentPos.subtract(previousPos);
            double effectiveSpeed = displacement.length() / dt;
            if (effectiveSpeed > com.frameflags.unstablepvppractice.primebot.perception.filter.DiscontinuityDetector.DEFAULT_DISPLACEMENT_THRESHOLD
                    || displacement.lengthSquared() > (com.frameflags.unstablepvppractice.primebot.perception.filter.DiscontinuityDetector.DEFAULT_DISPLACEMENT_THRESHOLD * com.frameflags.unstablepvppractice.primebot.perception.filter.DiscontinuityDetector.DEFAULT_DISPLACEMENT_THRESHOLD)) {
                discontinuous = true;
                delta = raw; // Teleport displacement is not continuous physical movement
            } else {
                delta = displacement.multiply(1.0 / dt);
            }
        } else {
            delta = raw;
        }

        Vec3d filtered = (filterState != null && filterState.valid())
                ? filterState.velocity()
                : delta;

        // Discrepancy between raw engine velocity and observed position delta
        double discrepancy = raw.distanceTo(delta);
        boolean anomalous = discontinuous || (discrepancy > VELOCITY_DISCREPANCY_THRESHOLD);

        // Confidence metric: higher when raw, delta, and filtered agree; lower under discrepancy or discontinuity
        double agreement = discontinuous ? 0.2 : Math.max(0.0, 1.0 - (discrepancy / 2.0));
        double confidence = (filterState != null && filterState.valid())
                ? Math.min(1.0, agreement * 0.5 + 0.5 * (1.0 / (1.0 + filterState.velocityVariance())))
                : agreement * 0.8;

        // Authoritative consensus:
        // 1. If discontinuous (teleport/pearl), reject delta and use filtered or raw to prevent velocity explosion.
        // 2. If valid filter and non-anomalous, use Kalman filtered estimate.
        // 3. Otherwise (physical discrepancy like knockback/step), use observed delta velocity.
        Vec3d authoritative;
        if (discontinuous) {
            authoritative = (filterState != null && filterState.valid()) ? filtered : raw;
        } else if (filterState != null && filterState.valid() && !anomalous) {
            authoritative = filtered;
        } else {
            authoritative = delta;
        }

        return new VelocityReport(authoritative, raw, delta, filtered, confidence, anomalous);
    }
}
