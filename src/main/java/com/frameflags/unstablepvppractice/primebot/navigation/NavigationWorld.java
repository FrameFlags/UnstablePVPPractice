package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Read-only view of the world used by the pure solver.
 *
 * <p>One primitive classification per cell keeps the search cheap and keeps
 * Minecraft types out of the navigation package. Implementations are expected
 * to cache: a single 16-expansion tick probes the same cells repeatedly.
 *
 * <p>{@link #UNKNOWN} is for unloaded chunks. It is deliberately treated as
 * impassable and not standable, so a search never plans through terrain it
 * has not observed.
 */
public interface NavigationWorld {

    byte AIR = 0;
    byte SOLID = 1;
    byte WATER = 2;
    byte CLIMBABLE = 3;
    byte LAVA = 4;
    byte UNKNOWN = 5;

    /** Classifies the block cell at the given coordinates. */
    byte kind(int x, int y, int z);

    /** No collision and not lava; air, water, and ladders qualify. */
    static boolean passable(byte kind) {
        return kind == AIR || kind == WATER || kind == CLIMBABLE;
    }

    /** Full or partial collision. Treated as blocking a feet or head cell. */
    static boolean solid(byte kind) {
        return kind == SOLID;
    }

    static boolean water(byte kind) {
        return kind == WATER;
    }

    static boolean climbable(byte kind) {
        return kind == CLIMBABLE;
    }

    static boolean lava(byte kind) {
        return kind == LAVA;
    }

    /** True when the cell has a solid block directly below it. */
    default boolean hasFloor(int x, int y, int z) {
        return solid(kind(x, y - 1, z));
    }

    /** True when the cell above is passable. */
    default boolean hasHeadroom(int x, int y, int z) {
        return passable(kind(x, y + 1, z));
    }
}
