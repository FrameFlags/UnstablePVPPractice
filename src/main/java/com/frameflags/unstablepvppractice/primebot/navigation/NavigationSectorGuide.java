package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Coarse sub-goal projection for goals outside the local search window.
 *
 * <p>A real abstract sector graph with portals is deferred. Phase 10 uses the
 * next-best hierarchy: clamp the goal into the local window, snap the
 * horizontal axes outward to a sector boundary, and let the controller chain
 * windows. Each window overlaps the next by one sector, so the route cannot
 * strand between sub-goals.
 */
public final class NavigationSectorGuide {

    private final int sectorSize;

    public NavigationSectorGuide(int sectorSize) {
        if (sectorSize < 2) {
            throw new IllegalArgumentException("sectorSize must be at least 2");
        }
        this.sectorSize = sectorSize;
    }

    public static NavigationSectorGuide defaults() {
        return new NavigationSectorGuide(8);
    }

    public int sectorSize() {
        return sectorSize;
    }

    /**
     * Returns the immediate target for a search rooted at {@code start}.
     *
     * <p>When the real goal fits the window it is returned unchanged. Otherwise
     * the result is inside the window and strictly closer to the goal on at
     * least one axis, so repeated calls advance.
     */
    public NavCell nextSubGoal(NavCell start, NavCell goal,
                               int horizontalRadius, int verticalRadius) {
        if (horizontalRadius <= 0 || verticalRadius <= 0) {
            throw new IllegalArgumentException("radii must be positive");
        }

        int dx = goal.x() - start.x();
        int dy = goal.y() - start.y();
        int dz = goal.z() - start.z();
        if (Math.abs(dx) <= horizontalRadius
                && Math.abs(dz) <= horizontalRadius
                && Math.abs(dy) <= verticalRadius) {
            return goal;
        }

        int cx = start.x() + clamp(dx, horizontalRadius);
        int cz = start.z() + clamp(dz, horizontalRadius);
        int cy = start.y() + clamp(dy, verticalRadius);

        // Snap along the direction of travel so the next window starts on a
        // sector edge rather than an arbitrary point.
        cx = snap(cx, start.x(), dx, horizontalRadius);
        cz = snap(cz, start.z(), dz, horizontalRadius);
        return new NavCell(cx, cy, cz);
    }

    private int snap(int projected, int origin, int delta, int radius) {
        if (delta == 0) return projected;
        int snapped = Math.floorDiv(projected, sectorSize) * sectorSize;
        if (delta > 0) snapped += sectorSize - 1;
        return Math.max(origin - radius, Math.min(origin + radius, snapped));
    }

    private static int clamp(int value, int radius) {
        return Math.max(-radius, Math.min(radius, value));
    }
}
