package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Immutable integer cell in the navigation grid.
 *
 * <p>The cell is the block position at the bot's feet. Packing matches the
 * vanilla {@code BlockPos} layout (26 bits x, 12 bits y, 26 bits z) so the
 * solver can use primitive long keys without allocating on every probe.
 *
 * @param x block x
 * @param y block y (feet level)
 * @param z block z
 */
public record NavCell(int x, int y, int z) {

    private static final long X_MASK = 0x3FFFFFFL;
    private static final long Z_MASK = 0x3FFFFFFL;
    private static final long Y_MASK = 0xFFFL;

    /** Packed key used by the solver's maps. */
    public long key() {
        return ((long) x & X_MASK) << 38
                | ((long) z & Z_MASK) << 12
                | ((long) y & Y_MASK);
    }

    /** Inverse of {@link #key()}. */
    public static NavCell fromKey(long key) {
        int x = (int) (key >> 38);
        int y = (int) (key << 52 >> 52);
        int z = (int) (key << 26 >> 38);
        return new NavCell(x, y, z);
    }

    /** Cell containing the given world position (floor semantics). */
    public static NavCell containing(double x, double y, double z) {
        return new NavCell(floor(x), floor(y), floor(z));
    }

    private static int floor(double value) {
        int truncated = (int) value;
        return value < truncated ? truncated - 1 : truncated;
    }

    public NavCell offset(int dx, int dy, int dz) {
        return new NavCell(x + dx, y + dy, z + dz);
    }

    /** Centre of the cell on the horizontal plane, at feet height. */
    public double centerX() {
        return x + 0.5;
    }

    public double centerZ() {
        return z + 0.5;
    }

    public double squaredDistanceTo(NavCell other) {
        double dx = (double) x - other.x;
        double dy = (double) y - other.y;
        double dz = (double) z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public double distanceTo(NavCell other) {
        return Math.sqrt(squaredDistanceTo(other));
    }

    public double horizontalDistanceTo(double worldX, double worldZ) {
        double dx = centerX() - worldX;
        double dz = centerZ() - worldZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Chebyshev horizontal distance, the natural metric for a square window. */
    public int horizontalChebyshev(NavCell other) {
        return Math.max(Math.abs(x - other.x), Math.abs(z - other.z));
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }
}
