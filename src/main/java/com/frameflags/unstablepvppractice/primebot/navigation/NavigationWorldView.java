package com.frameflags.unstablepvppractice.primebot.navigation;

import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/**
 * Minecraft-backed {@link NavigationWorld} for the pure solver.
 *
 * <p>Classification order matters and is not arbitrary:
 * <ol>
 *   <li>climbable first, because scaffolding is both climbable and collidable
 *       and the planner must treat it as a ladder, not a wall;</li>
 *   <li>collision next, because a waterlogged slab blocks a cell even though
 *       its fluid state is water;</li>
 *   <li>lava before water, never passable;</li>
 *   <li>water, passable and swimmable;</li>
 *   <li>air.</li>
 * </ol>
 *
 * <p>Every probe is cached for one navigation tick in a primitive
 * open-addressing table. A 16-expansion search probes a few hundred distinct
 * cells but asks about them many times; without the cache the bridge would
 * dominate the tick budget the solver is supposed to fit in.
 */
public final class NavigationWorldView implements NavigationWorld {

    private static final int CACHE_BITS = 12;
    private static final int CACHE_SIZE = 1 << CACHE_BITS;
    private static final int CACHE_MASK = CACHE_SIZE - 1;

    private final long[] keys = new long[CACHE_SIZE];
    private final byte[] values = new byte[CACHE_SIZE];
    private int cached;

    private ServerWorld world;
    private BlockPos.Mutable probe = new BlockPos.Mutable();

    /**
     * Points the view at the world for the next navigation tick and drops the
     * previous tick's cache. Must be called before the first {@link #kind}
     * probe of a tick.
     */
    public void beginTick(ServerWorld world) {
        this.world = world;
        if (cached > 0) {
            java.util.Arrays.fill(values, (byte) 0);
            cached = 0;
        }
    }

    /** Drops the world reference and cache, e.g. on disconnect or respawn. */
    public void clear() {
        this.world = null;
        if (cached > 0) {
            java.util.Arrays.fill(values, (byte) 0);
            cached = 0;
        }
    }

    public boolean isReady() {
        return world != null;
    }

    @Override
    public byte kind(int x, int y, int z) {
        if (world == null) return UNKNOWN;

        long key = pack(x, y, z);
        int slot = mix(key) & CACHE_MASK;
        while (values[slot] != 0) {
            if (keys[slot] == key) {
                return (byte) (values[slot] - 1);
            }
            slot = (slot + 1) & CACHE_MASK;
        }

        byte kind = classify(x, y, z);
        if (cached < CACHE_SIZE - 1) {
            keys[slot] = key;
            values[slot] = (byte) (kind + 1);
            cached++;
        }
        return kind;
    }

    private byte classify(int x, int y, int z) {
        // Never generate terrain to plan through it. isChunkLoaded(long) is the
        // same non-loading probe MaceController uses. The height guard keeps
        // out-of-world cells from reading as air above the build limit.
        if (y < world.getBottomY() || y >= world.getTopY()) return UNKNOWN;
        if (!world.isChunkLoaded(ChunkPos.toLong(x >> 4, z >> 4))) return UNKNOWN;

        probe.set(x, y, z);
        BlockState state = world.getBlockState(probe);

        if (state.isIn(BlockTags.CLIMBABLE)) return CLIMBABLE;
        if (!state.getCollisionShape(world, probe).isEmpty()) return SOLID;

        var fluid = state.getFluidState();
        if (fluid.isIn(FluidTags.LAVA)) return LAVA;
        if (fluid.isIn(FluidTags.WATER)) return WATER;
        return AIR;
    }

    /** Matches {@link NavCell#key()} so cache keys and solver keys agree. */
    private static long pack(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38
                | ((long) z & 0x3FFFFFFL) << 12
                | ((long) y & 0xFFFL);
    }

    private static int mix(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32));
    }

    /** True when the given block position is inside a loaded chunk. */
    public boolean isLoaded(int x, int z) {
        return world != null && world.isChunkLoaded(ChunkPos.toLong(x >> 4, z >> 4));
    }

    /**
     * Convenience for the controller: a cell is standable when it is passable
     * and either has a floor or is water (water is its own support).
     */
    public boolean isStandable(int x, int y, int z) {
        byte kind = kind(x, y, z);
        if (!NavigationWorld.passable(kind)) return false;
        if (!hasHeadroom(x, y, z)) return false;
        return NavigationWorld.water(kind) || hasFloor(x, y, z);
    }
}
