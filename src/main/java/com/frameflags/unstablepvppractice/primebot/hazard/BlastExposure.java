package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Vanilla's sampled blast exposure.
 *
 * <p>Damage does not use a single line of sight check. The engine walks the
 * target's bounding box on a grid whose step is {@code 1 / (2 * size + 1)}
 * per axis and counts the samples whose ray to the explosion origin is
 * clear. The resulting fraction is the exposure multiplied into the damage
 * falloff.
 *
 * <p>This is a centered variant of that grid: vanilla nudges x and z by a
 * sub-step offset, which moves samples by less than half a step. Centering
 * keeps the loop symmetric and the unit rows easy to reason about, while
 * keeping the same sample count and the same behavioral property: a body
 * behind cover loses exposure gradually, not all at once.
 */
public final class BlastExposure {

    private BlastExposure() {}

    /**
     * @return fraction of bbox samples with a clear line to the origin,
     *         {@code [0, 1]}
     */
    public static double exposure(BlastTarget target, double sourceX, double sourceY, double sourceZ,
                                  BlastOcclusion occlusion) {
        if (target == null || occlusion == null) return 0.0;

        double stepX = 1.0 / ((target.maxX() - target.minX()) * 2.0 + 1.0);
        double stepY = 1.0 / ((target.maxY() - target.minY()) * 2.0 + 1.0);
        double stepZ = 1.0 / ((target.maxZ() - target.minZ()) * 2.0 + 1.0);

        int clear = 0;
        int total = 0;
        for (double x = 0.0; x <= 1.0; x += stepX) {
            double sampleX = target.minX() + (target.maxX() - target.minX()) * x;
            for (double y = 0.0; y <= 1.0; y += stepY) {
                double sampleY = target.minY() + (target.maxY() - target.minY()) * y;
                for (double z = 0.0; z <= 1.0; z += stepZ) {
                    double sampleZ = target.minZ() + (target.maxZ() - target.minZ()) * z;
                    total++;
                    if (!occlusion.blocks(sampleX, sampleY, sampleZ, sourceX, sourceY, sourceZ)) {
                        clear++;
                    }
                }
            }
        }
        return total == 0 ? 0.0 : (double) clear / (double) total;
    }

    /** Distance from the target's feet to the blast origin. */
    public static double distance(BlastTarget target, double sourceX, double sourceY, double sourceZ) {
        double dx = target.x() - sourceX;
        double dy = target.y() - sourceY;
        double dz = target.z() - sourceZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Convenience: one blast's damage against one target. */
    public static double damage(BlastTarget target, double sourceX, double sourceY, double sourceZ,
                                double power, BlastOcclusion occlusion) {
        double exposure = exposure(target, sourceX, sourceY, sourceZ, occlusion);
        return ExplosionModel.damage(power, distance(target, sourceX, sourceY, sourceZ), exposure);
    }
}
