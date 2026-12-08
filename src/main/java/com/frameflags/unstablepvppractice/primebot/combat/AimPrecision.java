package com.frameflags.unstablepvppractice.primebot.combat;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Pure hit test for a noisy look direction.
 *
 * <p>Vanilla attacks use a ray against the target's axis-aligned hitbox. The
 * controller already knows the eye position and the jittered rotation, so it
 * can ask this class whether that direction would actually intersect the
 * target before committing the swing. This is the difference between an aimed
 * miss and a cosmetic arm swing that resets the attack cooldown.
 */
public final class AimPrecision {

    private static final double EPSILON = 1.0e-9;

    private AimPrecision() {}

    public static boolean hits(Vec3d eye, Vec3d direction, Box target) {
        return hits(eye, direction, target, MeleeRhythm.ATTACK_RANGE);
    }

    /**
     * Slab ray-box intersection with a maximum reach.
     *
     * @param eye       ray origin, normally {@code player.getEyePos()}
     * @param direction look direction; normalised here, zero vectors miss
     * @param target    target hitbox
     * @param maxDistance maximum reach in blocks
     * @return true when the ray enters the box between the eye and the reach
     */
    public static boolean hits(Vec3d eye, Vec3d direction, Box target, double maxDistance) {
        if (eye == null || direction == null || target == null || maxDistance <= 0.0) {
            return false;
        }
        double lengthSquared = direction.lengthSquared();
        if (lengthSquared < EPSILON) {
            return false;
        }

        Vec3d dir = direction.normalize();
        double tMin = 0.0;
        double tMax = maxDistance;

        double[] origin = {eye.x, eye.y, eye.z};
        double[] vector = {dir.x, dir.y, dir.z};
        double[] min = {target.minX, target.minY, target.minZ};
        double[] max = {target.maxX, target.maxY, target.maxZ};

        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(vector[axis]) < EPSILON) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) {
                    return false;
                }
                continue;
            }

            double t1 = (min[axis] - origin[axis]) / vector[axis];
            double t2 = (max[axis] - origin[axis]) / vector[axis];
            if (t1 > t2) {
                double swap = t1;
                t1 = t2;
                t2 = swap;
            }

            tMin = Math.max(tMin, t1);
            tMax = Math.min(tMax, t2);
            if (tMin > tMax) {
                return false;
            }
        }

        return tMax >= 0.0 && tMin <= maxDistance;
    }
}
