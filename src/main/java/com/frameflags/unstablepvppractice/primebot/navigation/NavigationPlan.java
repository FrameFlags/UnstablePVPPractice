package com.frameflags.unstablepvppractice.primebot.navigation;

import java.util.List;
import java.util.Objects;

/**
 * Read-only snapshot of what the navigation controller intends this tick.
 *
 * <p>This is the diagnostic and test surface: commands print it, the GameTest
 * asserts against it, and the controller never reads it back. It contains no
 * Minecraft types, matching the house plan/facts convention.
 *
 * @param status        controller state
 * @param start         cell the active (or last) search started from
 * @param goal          real destination; the target's feet cell or a manual goto
 * @param subGoal       local window target the active search is aimed at
 * @param path          smoothed route being followed, empty when searching
 * @param waypointIndex index of the active waypoint in {@code path}
 * @param nextMove      traversal kind of the active waypoint, null when none
 * @param manual        true when the goal came from {@code /primebot goto}
 * @param targetName    manual label or hostile player name
 * @param detail        short human-readable reason for the current state
 */
public record NavigationPlan(
        NavigationStatus status,
        NavCell start,
        NavCell goal,
        NavCell subGoal,
        List<NavigationStep> path,
        int waypointIndex,
        NavMove nextMove,
        boolean manual,
        String targetName,
        String detail
) {

    public static final NavigationPlan IDLE = new NavigationPlan(
            NavigationStatus.IDLE, null, null, null, List.of(), 0, null,
            false, "", "no target");

    public NavigationPlan {
        status = Objects.requireNonNull(status, "status");
        path = path == null ? List.of() : List.copyOf(path);
        targetName = targetName == null ? "" : targetName;
        detail = detail == null ? "" : detail;
    }

    public boolean hasPath() {
        return !path.isEmpty();
    }

    public int waypointsRemaining() {
        return Math.max(0, path.size() - waypointIndex);
    }

    /** Total cost of the waypoints not yet travelled. */
    public double remainingCost() {
        double total = 0.0;
        for (int i = Math.min(waypointIndex, path.size()); i < path.size(); i++) {
            total += path.get(i).cost();
        }
        return total;
    }
}
