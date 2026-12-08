package com.frameflags.unstablepvppractice.primebot.navigation;

import java.util.Objects;

/**
 * One run of a navigation path.
 *
 * <p>A step covers everything between two waypoints, not necessarily one
 * block: reconstruction emits cell-to-cell steps and {@link NavigationPath}
 * merges collinear walk, diagonal, and swim steps into runs. Jump, step-up,
 * drop and climb steps stay individual because the controller needs their
 * exact takeoff cell.
 *
 * @param from         cell the run starts in
 * @param to           cell the run ends in
 * @param move         traversal kind
 * @param requiresJump true when the controller must press jump during the run
 * @param cost         accumulated A* cost for the run
 */
public record NavigationStep(
        NavCell from,
        NavCell to,
        NavMove move,
        boolean requiresJump,
        double cost
) {

    public NavigationStep {
        from = Objects.requireNonNull(from, "from");
        to = Objects.requireNonNull(to, "to");
        move = Objects.requireNonNull(move, "move");
        if (cost < 0.0 || !Double.isFinite(cost)) {
            throw new IllegalArgumentException("cost must be finite and non-negative: " + cost);
        }
    }

    public int dx() {
        return Integer.signum(to.x() - from.x());
    }

    public int dy() {
        return Integer.signum(to.y() - from.y());
    }

    public int dz() {
        return Integer.signum(to.z() - from.z());
    }

    /** True when this step lands in the same cell it starts from. */
    public boolean isStationary() {
        return from.equals(to);
    }
}
