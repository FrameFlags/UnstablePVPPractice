package com.frameflags.unstablepvppractice.primebot.perception.spatial;

import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;

/**
 * Pure mathematical calculations for relative spatial geometry and kinematics
 * between an observer (PrimeBot) and an observed target.
 */
public final class RelativeGeometry {

    private RelativeGeometry() {}

    /**
     * Calculates the relative position vector pointing from observer to target:
     * {@code r = targetPos - observerPos}.
     */
    public static Vec3d relativePosition(Vec3d observerPos, Vec3d targetPos) {
        if (observerPos == null || targetPos == null) return Vec3d.ZERO;
        return targetPos.subtract(observerPos);
    }

    /**
     * Calculates the relative velocity vector:
     * {@code v_rel = targetVel - observerVel}.
     */
    public static Vec3d relativeVelocity(Vec3d observerVel, Vec3d targetVel) {
        if (observerVel == null || targetVel == null) return Vec3d.ZERO;
        return targetVel.subtract(observerVel);
    }

    /**
     * Calculates the closing velocity (rate at which the distance between observer and target is decreasing).
     *
     * <p>Formula: {@code closingVelocity = - (r • v_rel) / |r|}
     * <ul>
     *   <li>Positive value: target is closing distance toward the observer.</li>
     *   <li>Negative value: target is moving away / opening distance.</li>
     *   <li>Zero: distance is stationary or motion is purely perpendicular.</li>
     * </ul>
     */
    public static double closingVelocity(Vec3d observerPos, Vec3d observerVel, Vec3d targetPos, Vec3d targetVel) {
        if (observerPos == null || targetPos == null || observerVel == null || targetVel == null) {
            return 0.0;
        }

        Vec3d r = targetPos.subtract(observerPos);
        double dist = r.length();
        if (dist < 1e-6) {
            return 0.0;
        }

        Vec3d vRel = targetVel.subtract(observerVel);
        // Rate of change of distance: d(dist)/dt = (r • vRel) / dist
        // Closing velocity is the negative rate of change: -d(dist)/dt
        double rateOfSeparation = r.dotProduct(vRel) / dist;
        return -rateOfSeparation;
    }

    /**
     * Calculates the total angular deviation in degrees [0, 180] between the observer's
     * current look direction (yaw, pitch) and the vector to the target point.
     */
    public static float angleFromView(Vec3d observerEye, float yaw, float pitch, Vec3d targetPos) {
        if (observerEye == null || targetPos == null) return 180.0f;

        Vec3d toTarget = targetPos.subtract(observerEye);
        double len = toTarget.length();
        if (len < 1e-6) return 0.0f;

        Vec3d lookDir = RotationMath.toDirectionVector(yaw, pitch);
        Vec3d targetDir = toTarget.multiply(1.0 / len);

        double dot = lookDir.dotProduct(targetDir);
        // Clamp to [-1.0, 1.0] to prevent acos domain error
        dot = Math.max(-1.0, Math.min(1.0, dot));
        return (float) Math.toDegrees(Math.acos(dot));
    }

    /**
     * Calculates the signed horizontal angle offset in degrees [-180, +180) from observer's
     * yaw to the target position.
     * Positive = target is to the right (clockwise), Negative = target is to the left.
     */
    public static float horizontalAngleOffset(float observerYaw, Vec3d observerPos, Vec3d targetPos) {
        if (observerPos == null || targetPos == null) return 0.0f;
        RotationMath.Rotation desired = RotationMath.lookAt(observerPos, targetPos);
        return RotationMath.angleDifference(observerYaw, desired.yaw());
    }

    /**
     * Calculates the signed vertical angle offset in degrees [-90, +90] from observer's
     * pitch to the target position.
     * Positive = target is below current look, Negative = target is above current look.
     */
    public static float verticalAngleOffset(float observerPitch, Vec3d observerEye, Vec3d targetPos) {
        if (observerEye == null || targetPos == null) return 0.0f;
        RotationMath.Rotation desired = RotationMath.lookAt(observerEye, targetPos);
        return desired.pitch() - observerPitch;
    }
}
