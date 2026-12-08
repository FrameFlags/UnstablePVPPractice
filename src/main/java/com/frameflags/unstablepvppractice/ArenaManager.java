package com.frameflags.unstablepvppractice;

import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Placement helpers for arena maps. The arenas themselves are real bundled
 * worlds; this only finds standable ground and spreads out the opponents.
 */
public final class ArenaManager {
    private static final int SEARCH_RADIUS = 24;
    private static final double BOT_RING_RADIUS = 5.0;

    private ArenaManager() {
    }

    /**
     * Finds the first spot near (x, hintY, z) with two air blocks above solid
     * ground. Searches downward first so a spawn hint above a roof lands on
     * the floor, then upward as a fallback.
     */
    public static Vec3d findSafeSpot(ServerWorld world, double x, double hintY, double z) {
        int xi = MathHelper.floor(x);
        int zi = MathHelper.floor(z);
        int base = MathHelper.floor(hintY);
        BlockPos.Mutable pos = new BlockPos.Mutable();

        for (int y = base + SEARCH_RADIUS; y >= base - SEARCH_RADIUS; y--) {
            if (isSafe(world, pos, xi, y, zi)) {
                return new Vec3d(xi + 0.5, y, zi + 0.5);
            }
        }

        // Nothing standable in the exact column: widen out in rings.
        for (int radius = 1; radius <= 8; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    for (int y = base + SEARCH_RADIUS; y >= base - SEARCH_RADIUS; y--) {
                        if (isSafe(world, pos, xi + dx, y, zi + dz)) {
                            return new Vec3d(xi + dx + 0.5, y, zi + dz + 0.5);
                        }
                    }
                }
            }
        }
        return new Vec3d(xi + 0.5, base, zi + 0.5);
    }

    private static boolean isSafe(ServerWorld world, BlockPos.Mutable pos, int x, int y, int z) {
        pos.set(x, y, z);
        if (!world.getBlockState(pos).isAir()) {
            return false;
        }
        pos.set(x, y + 1, z);
        if (!world.getBlockState(pos).isAir()) {
            return false;
        }
        pos.set(x, y - 1, z);
        BlockState below = world.getBlockState(pos);
        return below.isSolidBlock(world, pos);
    }

    /** Ring of safe spawn points around the player. */
    public static List<Vec3d> botSpawns(ServerWorld world, Vec3d base, int count) {
        List<Vec3d> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double angle = (Math.PI * 2 * i) / Math.max(1, count);
            double radius = BOT_RING_RADIUS + (i % 3);
            double x = base.x + Math.cos(angle) * radius;
            double z = base.z + Math.sin(angle) * radius;
            out.add(findSafeSpot(world, x, base.y, z));
        }
        return out;
    }
}
