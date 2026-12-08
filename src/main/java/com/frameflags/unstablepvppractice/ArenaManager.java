package com.frameflags.unstablepvppractice;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/**
 * Builds a themed, breakable arena in a fixed region of the current world.
 * Terrain outside the region is untouched. Generation is idempotent: clearing
 * and rebuilding the same region always produces the same arena.
 */
public final class ArenaManager {
    public static final int CENTER_X = 10000;
    public static final int CENTER_Z = 10000;
    public static final int FLOOR_Y = 64;
    public static final int RADIUS = 16;
    public static final int WALL_HEIGHT = 5;

    private ArenaManager() {
    }

    public static void prepare(ServerWorld world, ContentData.ArenaDef arena) {
        Block floor = block(arena == null ? null : arena.floor, Blocks.STONE_BRICKS);
        Block wall = block(arena == null ? null : arena.wall, Blocks.COBBLESTONE);
        Block pillar = block(arena == null ? null : arena.pillar, Blocks.STONE_BRICKS);
        Block accent = block(arena == null ? null : arena.accent, Blocks.POLISHED_ANDESITE);

        BlockPos.Mutable pos = new BlockPos.Mutable();

        // Clear the interior plus headroom so repeated matches always start clean.
        for (int y = FLOOR_Y; y < FLOOR_Y + 14; y++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    world.setBlockState(pos.set(CENTER_X + dx, y, CENTER_Z + dz),
                            Blocks.AIR.getDefaultState());
                }
            }
        }

        // Solid base and themed floor (sealed so nothing can fall through).
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                world.setBlockState(pos.set(CENTER_X + dx, FLOOR_Y - 1, CENTER_Z + dz),
                        floor.getDefaultState());
                world.setBlockState(pos.set(CENTER_X + dx, FLOOR_Y - 2, CENTER_Z + dz),
                        Blocks.STONE.getDefaultState());
                world.setBlockState(pos.set(CENTER_X + dx, FLOOR_Y - 3, CENTER_Z + dz),
                        Blocks.BEDROCK.getDefaultState());
            }
        }

        // Walls with an accent cap.
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (Math.abs(dx) != RADIUS && Math.abs(dz) != RADIUS) {
                    continue;
                }
                for (int y = FLOOR_Y; y < FLOOR_Y + WALL_HEIGHT; y++) {
                    world.setBlockState(pos.set(CENTER_X + dx, y, CENTER_Z + dz),
                            wall.getDefaultState());
                }
                world.setBlockState(pos.set(CENTER_X + dx, FLOOR_Y + WALL_HEIGHT, CENTER_Z + dz),
                        accent.getDefaultState());
            }
        }

        // Corner pillars rising above the walls.
        for (int dx : new int[]{-RADIUS, RADIUS}) {
            for (int dz : new int[]{-RADIUS, RADIUS}) {
                for (int y = FLOOR_Y + WALL_HEIGHT; y < FLOOR_Y + WALL_HEIGHT + 4; y++) {
                    world.setBlockState(pos.set(CENTER_X + dx, y, CENTER_Z + dz),
                            pillar.getDefaultState());
                }
            }
        }
    }

    /** Where the player stands when a match starts. */
    public static double[] playerSpawn() {
        return new double[]{CENTER_X + 0.5, FLOOR_Y, CENTER_Z - 8 + 0.5};
    }

    /** Spreads bot spawn points across the far half of the arena. */
    public static double[] botSpawn(int index, int count) {
        double spread = (index - (count - 1) / 2.0) * 2.0;
        double x = CENTER_X + 0.5 + Math.max(-12.0, Math.min(12.0, spread));
        double z = CENTER_Z + 8.5 + (index % 3) * 1.5;
        return new double[]{x, FLOOR_Y, z};
    }

    private static Block block(String id, Block fallback) {
        if (id == null) {
            return fallback;
        }
        Identifier identifier = Identifier.tryParse(id);
        if (identifier == null || !Registries.BLOCK.containsId(identifier)) {
            return fallback;
        }
        return Registries.BLOCK.get(identifier);
    }
}
