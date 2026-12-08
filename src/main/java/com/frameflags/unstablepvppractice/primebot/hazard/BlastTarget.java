package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * One entity's blast geometry: feet position, bounding box, health.
 *
 * <p>Vanilla measures blast distance from the entity position (feet) but
 * samples exposure across the bounding box. Keeping both here makes that
 * split explicit and keeps the solver free of Minecraft types.
 */
public record BlastTarget(
    double x,
    double y,
    double z,
    double minX,
    double minY,
    double minZ,
    double maxX,
    double maxY,
    double maxZ,
    float health
) {
    public BlastTarget {
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            throw new IllegalArgumentException("bbox max below min");
        }
        health = Math.max(0.0f, health);
    }

    /** Player-shaped box at a feet position, 0.6 x 1.8 x 0.6. */
    public static BlastTarget player(double x, double y, double z, float health) {
        return new BlastTarget(x, y, z, x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3, health);
    }

    public double squaredDistanceTo(double tx, double ty, double tz) {
        double dx = x - tx;
        double dy = y - ty;
        double dz = z - tz;
        return dx * dx + dy * dy + dz * dz;
    }
}
