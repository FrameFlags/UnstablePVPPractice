package com.frameflags.unstablepvppractice.primebot.perception.spatial;

import net.minecraft.util.math.Vec3d;

/**
 * Pure mathematical utilities for spatial distance calculations.
 *
 * <p>Centralizes 3D Euclidean, 2D horizontal (XZ plane), and 1D vertical (Y axis)
 * metrics to eliminate redundant distance calculations across the perception and decision layers.
 */
public final class DistanceMath {

    private DistanceMath() {}

    /**
     * Calculates the standard 3D Euclidean distance between two points.
     */
    public static double euclidean(Vec3d a, Vec3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double dz = b.z - a.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Calculates the squared 3D Euclidean distance between two points.
     * Preferred for performance-sensitive range checks to avoid square root computation.
     */
    public static double squared(Vec3d a, Vec3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double dz = b.z - a.z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Calculates the 2D horizontal distance in the XZ plane, ignoring vertical elevation.
     */
    public static double horizontal(Vec3d a, Vec3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = b.x - a.x;
        double dz = b.z - a.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * Calculates the squared 2D horizontal distance in the XZ plane.
     */
    public static double horizontalSquared(Vec3d a, Vec3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = b.x - a.x;
        double dz = b.z - a.z;
        return dx * dx + dz * dz;
    }

    /**
     * Calculates the signed vertical difference (b.y - a.y).
     * Positive indicates point b is above point a.
     */
    public static double verticalDifference(Vec3d a, Vec3d b) {
        if (a == null || b == null) return 0.0;
        return b.y - a.y;
    }

    /**
     * Calculates the absolute vertical distance |b.y - a.y|.
     */
    public static double verticalDistance(Vec3d a, Vec3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        return Math.abs(b.y - a.y);
    }

    // ── Aliases ──────────────────────────────────────────────────────────

    public static double distance3D(Vec3d a, Vec3d b) {
        return euclidean(a, b);
    }

    public static double squaredDistance3D(Vec3d a, Vec3d b) {
        return squared(a, b);
    }

    public static double horizontalDistance(Vec3d a, Vec3d b) {
        return horizontal(a, b);
    }
}
