package com.frameflags.unstablepvppractice;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Placement helpers for arena maps. The arenas are real bundled worlds; this
 * finds standable surface ground and spreads the opponents out around the
 * player without ever leaving them in a wall, a fluid or the void.
 */
public final class ArenaManager {
    private static final int COLUMN_SCAN_DEPTH = 96;
    private static final int RING_SEARCH = 8;
    private static final double BOT_MAX_DISTANCE = 50.0;
    private static final double BOT_MIN_SEPARATION = 3.0;
    private static final int MAX_PLACEMENT_ATTEMPTS = 32;

    private ArenaManager() {
    }

    /**
     * Topmost standable surface spot at (x, z), widening to nearby columns
     * when the exact column is over void. Returns null when nothing is safe.
     */
    public static Vec3d findSurfaceSpot(ServerWorld world, double x, double z) {
        int xi = MathHelper.floor(x);
        int zi = MathHelper.floor(z);

        Vec3d direct = surfaceAtColumn(world, xi, zi);
        if (direct != null) {
            return direct;
        }
        for (int radius = 1; radius <= RING_SEARCH; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    Vec3d spot = surfaceAtColumn(world, xi + dx, zi + dz);
                    if (spot != null) {
                        return spot;
                    }
                }
            }
        }
        return null;
    }

    private static Vec3d surfaceAtColumn(ServerWorld world, int x, int z) {
        int top = Math.min(
                world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z),
                world.getTopY());
        int bottom = Math.max(world.getBottomY() + 2, top - COLUMN_SCAN_DEPTH);
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = top; y >= bottom; y--) {
            if (isSafe(world, pos, x, y, z)) {
                return new Vec3d(x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    /**
     * Full player-sized check: collision-free feet and head, solid non-leaf
     * ground, no fluid underfoot and no damaging blocks.
     */
    private static boolean isSafe(ServerWorld world, BlockPos.Mutable pos, int x, int y, int z) {
        if (y <= world.getBottomY() + 1) {
            return false;
        }
        pos.set(x, y, z);
        BlockState feet = world.getBlockState(pos);
        if (!feet.getCollisionShape(world, pos).isEmpty() || isHazard(feet)
                || !feet.getFluidState().isEmpty()) {
            return false;
        }
        pos.set(x, y + 1, z);
        BlockState head = world.getBlockState(pos);
        if (!head.getCollisionShape(world, pos).isEmpty() || isHazard(head)
                || !head.getFluidState().isEmpty()) {
            return false;
        }
        pos.set(x, y - 1, z);
        BlockState below = world.getBlockState(pos);
        return below.isSolidBlock(world, pos)
                && !below.isIn(BlockTags.LEAVES)
                && below.getFluidState().isEmpty()
                && !isHazard(below);
    }

    private static boolean isHazard(BlockState state) {
        return state.isOf(Blocks.WATER) || state.isOf(Blocks.LAVA)
                || state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE)
                || state.isOf(Blocks.CACTUS) || state.isOf(Blocks.POWDER_SNOW)
                || state.isOf(Blocks.SWEET_BERRY_BUSH) || state.isOf(Blocks.MAGMA_BLOCK)
                || state.isOf(Blocks.CAMPFIRE) || state.isOf(Blocks.SOUL_CAMPFIRE)
                || state.isOf(Blocks.WITHER_ROSE) || state.isOf(Blocks.POINTED_DRIPSTONE)
                || state.isOf(Blocks.COBWEB);
    }

    /**
     * Plans one safe surface position per bot, all within
     * {@link #BOT_MAX_DISTANCE} horizontal blocks of the player and separated
     * from each other. Returns null when the arena cannot fit them - the
     * caller must abort rather than place bots unsafely.
     */
    public static List<Vec3d> planBotSpawns(ServerWorld world, Vec3d playerPos,
                                             float playerYaw, int count) {
        List<Vec3d> spawns = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Vec3d found = null;
            for (int attempt = 0; attempt < MAX_PLACEMENT_ATTEMPTS && found == null; attempt++) {
                double fraction = count == 1 ? 0.5 : (i + 0.5) / count;
                double radius = Math.min(BOT_MAX_DISTANCE - 1.0,
                        10.0 + fraction * 35.0 + (attempt % 4) * 2.0);
                // The first bot sits exactly on the player's view ray (yaw 0
                // faces +Z), the rest spread evenly around the ring.
                double baseAngle = Math.toRadians(playerYaw + 90.0);
                double angle = i == 0
                        ? baseAngle
                        : baseAngle + Math.PI * 2.0 * i / count + attempt * 0.618;
                double x = playerPos.x + Math.cos(angle) * radius;
                double z = playerPos.z + Math.sin(angle) * radius;

                Vec3d spot = findSurfaceSpot(world, x, z);
                if (spot == null) {
                    continue;
                }
                double dx = spot.x - playerPos.x;
                double dz = spot.z - playerPos.z;
                if (Math.sqrt(dx * dx + dz * dz) > BOT_MAX_DISTANCE) {
                    continue;
                }
                boolean tooClose = false;
                for (Vec3d other : spawns) {
                    if (other.squaredDistanceTo(spot)
                            < BOT_MIN_SEPARATION * BOT_MIN_SEPARATION) {
                        tooClose = true;
                        break;
                    }
                }
                if (!tooClose) {
                    found = spot;
                }
            }
            if (found == null) {
                return null;
            }
            spawns.add(found);
        }
        return spawns;
    }
}
