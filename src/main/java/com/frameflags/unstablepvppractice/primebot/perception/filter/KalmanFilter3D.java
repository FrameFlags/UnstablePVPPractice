package com.frameflags.unstablepvppractice.primebot.perception.filter;

import net.minecraft.util.math.Vec3d;

/**
 * High-performance, zero-allocation 3D constant-velocity Kalman Filter.
 *
 * <p>Decomposes into three independent, decoupled 1D Kalman filters (X, Y, Z).
 * Incorporates continuous-time process noise, measurement covariance,
 * teleport/discontinuity detection, and strict numerical safety bounds (NaN/Infinity protection).
 */
public final class KalmanFilter3D implements StateEstimator {

    public static final double DEFAULT_PROCESS_NOISE_Q = 0.05;
    public static final double DEFAULT_MEASUREMENT_NOISE_R = 0.01;
    public static final double INITIAL_POSITION_VARIANCE = 1.0;
    public static final double INITIAL_VELOCITY_VARIANCE = 1.0;
    public static final double MIN_VARIANCE = 1e-6;
    public static final double MAX_VELOCITY_CLAMP = 10.0;

    private final DiscontinuityDetector discontinuityDetector;
    private final double q;
    private final double r;

    // Filter 1D inner state per axis
    private static final class AxisFilter {
        double p;
        double v;
        double p_pp;
        double p_pv;
        double p_vv;

        void reset(double initialPos, double initialVel) {
            this.p = sanitize(initialPos, 0.0);
            this.v = clampVel(sanitize(initialVel, 0.0));
            this.p_pp = INITIAL_POSITION_VARIANCE;
            this.p_pv = 0.0;
            this.p_vv = INITIAL_VELOCITY_VARIANCE;
        }

        void predict(double dt, double q) {
            double dt2 = dt * dt;
            double dt3 = dt2 * dt;
            double dt4 = dt3 * dt;

            // State extrapolation
            this.p = this.p + this.v * dt;
            // v remains constant in constant-velocity model

            // Covariance extrapolation: P = F * P * F^T + Q
            double new_pp = p_pp + dt * (p_pv + p_pv) + dt2 * p_vv + 0.25 * q * dt4;
            double new_pv = p_pv + dt * p_vv + 0.5 * q * dt3;
            double new_vv = p_vv + q * dt2;

            this.p_pp = Math.max(MIN_VARIANCE, new_pp);
            this.p_pv = new_pv;
            this.p_vv = Math.max(MIN_VARIANCE, new_vv);
        }

        void update(double z, double r) {
            double measurement = sanitize(z, this.p);

            // Innovation (measurement residual)
            double y = measurement - this.p;

            // Innovation covariance
            double s = this.p_pp + r;
            if (s < 1e-9) s = 1e-9;

            // Optimal Kalman gain
            double kp = this.p_pp / s;
            double kv = this.p_pv / s;

            // Updated state estimate
            this.p = this.p + kp * y;
            this.v = clampVel(this.v + kv * y);

            // Updated covariance estimate: P = (I - K*H) * P
            double updated_pp = (1.0 - kp) * this.p_pp;
            double updated_pv = (1.0 - kp) * this.p_pv;
            double updated_vv = this.p_vv - kv * this.p_pv;

            this.p_pp = Math.max(MIN_VARIANCE, updated_pp);
            this.p_pv = updated_pv;
            this.p_vv = Math.max(MIN_VARIANCE, updated_vv);
        }

        private static double sanitize(double val, double fallback) {
            if (Double.isNaN(val) || Double.isInfinite(val)) return fallback;
            return val;
        }

        private static double clampVel(double vel) {
            if (vel > MAX_VELOCITY_CLAMP) return MAX_VELOCITY_CLAMP;
            if (vel < -MAX_VELOCITY_CLAMP) return -MAX_VELOCITY_CLAMP;
            return vel;
        }
    }

    private final AxisFilter xFilter = new AxisFilter();
    private final AxisFilter yFilter = new AxisFilter();
    private final AxisFilter zFilter = new AxisFilter();

    private long lastTick;
    private boolean initialized;
    private int updateCount;

    public KalmanFilter3D() {
        this(DEFAULT_PROCESS_NOISE_Q, DEFAULT_MEASUREMENT_NOISE_R, new DiscontinuityDetector());
    }

    public KalmanFilter3D(double processNoiseQ, double measurementNoiseR, DiscontinuityDetector discontinuityDetector) {
        this.q = processNoiseQ;
        this.r = measurementNoiseR;
        this.discontinuityDetector = discontinuityDetector != null ? discontinuityDetector : new DiscontinuityDetector();
    }

    @Override
    public void reset(Vec3d initialPosition, Vec3d initialVelocity, long tick) {
        Vec3d pos = initialPosition != null ? initialPosition : Vec3d.ZERO;
        Vec3d vel = initialVelocity != null ? initialVelocity : Vec3d.ZERO;

        xFilter.reset(pos.x, vel.x);
        yFilter.reset(pos.y, vel.y);
        zFilter.reset(pos.z, vel.z);

        this.lastTick = tick;
        this.initialized = true;
        this.updateCount = 1;
    }

    @Override
    public void predict(double dt) {
        if (!initialized || dt <= 0.0) return;
        xFilter.predict(dt, q);
        yFilter.predict(dt, q);
        zFilter.predict(dt, q);
    }

    @Override
    public void update(Vec3d measuredPosition, long tick) {
        if (measuredPosition == null) return;

        if (!initialized) {
            reset(measuredPosition, Vec3d.ZERO, tick);
            return;
        }

        Vec3d predictedPos = new Vec3d(xFilter.p, yFilter.p, zFilter.p);

        // Discontinuity / teleportation guard
        if (discontinuityDetector.isDiscontinuous(predictedPos, measuredPosition)) {
            // Discontinuity detected: reset filter to clear spurious momentum
            reset(measuredPosition, Vec3d.ZERO, tick);
            return;
        }

        // Calculate tick elapsed
        double dt = (lastTick > 0 && tick > lastTick) ? (double) (tick - lastTick) : 1.0;
        predict(dt);

        xFilter.update(measuredPosition.x, r);
        yFilter.update(measuredPosition.y, r);
        zFilter.update(measuredPosition.z, r);

        this.lastTick = tick;
        this.updateCount++;
    }

    @Override
    public FilterState getState() {
        if (!initialized) {
            return FilterState.UNINITIALIZED;
        }

        Vec3d pos = new Vec3d(xFilter.p, yFilter.p, zFilter.p);
        Vec3d vel = new Vec3d(xFilter.v, yFilter.v, zFilter.v);
        double maxPosVar = Math.max(xFilter.p_pp, Math.max(yFilter.p_pp, zFilter.p_pp));
        double maxVelVar = Math.max(xFilter.p_vv, Math.max(yFilter.p_vv, zFilter.p_vv));

        return new FilterState(pos, vel, maxPosVar, maxVelVar, lastTick, true);
    }

    @Override
    public boolean isInitialized() {
        return initialized;
    }

    public int getUpdateCount() {
        return updateCount;
    }
}
