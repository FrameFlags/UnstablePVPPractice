package com.frameflags.unstablepvppractice.primebot.simulation;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Builds the flat, walled arena a duel batch runs in.
 *
 * <p>The floor is one block below the base, so a bot spawned at {@code base.y
 * + 1} lands on it. The ring is barrier, which is solid and invisible: it keeps
 * the fight inside without painting a visible box, and it also stops arrows
 * from leaving the arena. The interior is cleared to air first.
 *
 * <p>The command centers the arena away from the operator. A teamless bot
 * targets the nearest hostile player, and the operator standing in the ring
 * would become a third combatant.
 */
public final class DuelArena {

    public static final int RADIUS = 6;
    public static final int WALL_HEIGHT = 5;

    private DuelArena() {
    }

    /** Builds the arena and returns the number of block writes. */
    public static int build(ServerWorld world, Vec3d base) {
        BlockPos center = BlockPos.ofFloored(base);
        int changed = 0;

        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                changed += place(world, center.add(dx, -1, dz), Blocks.STONE_BRICKS);
                for (int dy = 0; dy < WALL_HEIGHT; dy++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    boolean edge = Math.abs(dx) == RADIUS || Math.abs(dz) == RADIUS;
                    changed += place(world, pos, edge ? Blocks.BARRIER : Blocks.AIR);
                }
            }
        }
        return changed;
    }

    private static int place(ServerWorld world, BlockPos pos, net.minecraft.block.Block block) {
        BlockState state = block.getDefaultState();
        if (world.getBlockState(pos).equals(state)) {
            return 0;
        }
        world.setBlockState(pos, state, net.minecraft.block.Block.NOTIFY_ALL);
        return 1;
    }
}
