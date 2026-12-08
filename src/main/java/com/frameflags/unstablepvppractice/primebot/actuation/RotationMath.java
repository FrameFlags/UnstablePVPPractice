package com.frameflags.unstablepvppractice.primebot.actuation;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Pure mathematical utilities for player rotation, angular differences,
 * interpolation, and coordinate-to-angle translations.
 *
 * <p>All methods are pure functions without side effects or entity mutations,
 * making them 100% deterministic and unit-testable.
 */
public final class RotationMath {

    public static final float MIN_PITCH = -90.0f;
    public static final float MAX_PITCH = 90.0f;

    private RotationMath() {}

    /**
     * Immutable representation of a 2D look angle (yaw, pitch).
     */
    public record Rotation(float yaw, float pitch) {
        public Rotation {
            yaw = normalizeYaw(yaw);
            pitch = clampPitch(pitch);
        }
    }

    /**
     * Normalizes a yaw angle into the standard Minecraft range {@code [-180.0, +180.0)}.
     *
     * <p>Handles wraparound seamlessly (e.g. 185° -> -175°, 360° -> 0°, -190° -> 170°).
     */
    public static float normalizeYaw(float yaw) {
        float normalized = yaw % 360.0f;
        if (normalized >= 180.0f) {
            normalized -= 360.0f;
        } else if (normalized < -180.0f) {
            normalized += 360.0f;
        }
        return normalized;
    }

    /**
     * Clamps pitch into the physical Minecraft range {@code [-90.0, +90.0]}.
     *
     * <p>-90° looks directly up into the sky; +90° looks directly down into the ground.
     */
    public static float clampPitch(float pitch) {
        return MathHelper.clamp(pitch, MIN_PITCH, MAX_PITCH);
    }

    /**
     * Calculates the shortest signed angular difference between two yaw angles.
     *
     * <p>Returns a value in {@code [-180.0, +180.0]}. Positive values indicate
     * clockwise turn, negative indicate counter-clockwise.
     */
    public static float angleDifference(float from, float to) {
        float diff = normalizeYaw(to) - normalizeYaw(from);
        return normalizeYaw(diff);
    }

    /**
     * Advances {@code current} angle toward {@code target} by at most {@code maxStep} degrees,
     * taking the shortest rotational path around the circle.
     *
     * @param current  starting angle in degrees
     * @param target   desired target angle in degrees
     * @param maxStep  maximum allowed change this tick (must be non-negative)
     * @return the stepped angle
     */
    public static float stepAngle(float current, float target, float maxStep) {
        if (maxStep <= 0.0f) {
            return normalizeYaw(current);
        }
        float diff = angleDifference(current, target);
        if (Math.abs(diff) <= maxStep) {
            return normalizeYaw(target);
        }
        float step = Math.signum(diff) * maxStep;
        return normalizeYaw(current + step);
    }

    /**
     * Advances pitch toward target pitch, clamped to {@code [-90.0, +90.0]}.
     *
     * @param currentPitch starting pitch
     * @param targetPitch  target pitch
     * @param maxStep      maximum change allowed
     * @return stepped pitch
     */
    public static float stepPitch(float currentPitch, float targetPitch, float maxStep) {
        float clampedCurrent = clampPitch(currentPitch);
        float clampedTarget = clampPitch(targetPitch);
        if (maxStep <= 0.0f) {
            return clampedCurrent;
        }
        float diff = clampedTarget - clampedCurrent;
        if (Math.abs(diff) <= maxStep) {
            return clampedTarget;
        }
        return clampPitch(clampedCurrent + Math.signum(diff) * maxStep);
    }

    /**
     * Calculates the exact (yaw, pitch) needed to look from {@code eyePos} toward {@code targetPos}.
     *
     * @param eyePos    observer eye position
     * @param targetPos target world position
     * @return calculated Rotation (normalized yaw, clamped pitch)
     */
    public static Rotation lookAt(Vec3d eyePos, Vec3d targetPos) {
        double dx = targetPos.x - eyePos.x;
        double dy = targetPos.y - eyePos.y;
        double dz = targetPos.z - eyePos.z;

        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);

        // Minecraft convention: yaw 0 = south (+Z), yaw 90 = west (-X),
        // yaw 180 = north (-Z), yaw -90 = east (+X)
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));

        // Pitch: negative is up, positive is down
        float pitch;
        if (horizontalDistance < 1e-6) {
            // Looking straight up or straight down
            pitch = dy > 0 ? MIN_PITCH : MAX_PITCH;
        } else {
            pitch = (float) Math.toDegrees(-Math.atan2(dy, horizontalDistance));
        }

        return new Rotation(yaw, pitch);
    }

    /**
     * Converts a (yaw, pitch) angle pair into a normalized 3D forward direction vector.
     *
     * <p>This is the exact inverse of {@link #lookAt}: yaw {@code 90} is west
     * ({@code -X}) and yaw {@code -90} is east ({@code +X}). Negating yaw here
     * and again in {@code sin} mirrors the X component, which silently points
     * every diagonal look the wrong way.
     */
    public static Vec3d toDirectionVector(float yaw, float pitch) {
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(-pitch);

        double x = -Math.sin(yawRad) * Math.cos(pitchRad);
        double y = Math.sin(pitchRad);
        double z = Math.cos(yawRad) * Math.cos(pitchRad);

        return new Vec3d(x, y, z).normalize();
    }
}
