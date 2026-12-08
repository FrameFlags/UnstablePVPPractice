package com.frameflags.unstablepvppractice.primebot.navigation;

import java.util.List;
import java.util.Objects;

/**
 * Outcome of one incremental A* slice.
 *
 * <p>{@link Status#RUNNING} means the caller should advance again next tick.
 * A finished search is cached by the solver, so repeated calls return the
 * same result without doing work.
 *
 * @param status            current search state
 * @param path              complete smoothed path on success, empty otherwise
 * @param expandedThisTick  nodes expanded by this call
 * @param totalExpanded     nodes expanded since the search started
 * @param detail            short failure or progress reason for diagnostics
 * @param partial           true when the path stops at the last observed cell
 *                          instead of the goal, because the frontier ran into
 *                          an unloaded chunk
 */
public record NavigationSearchResult(
        Status status,
        List<NavigationStep> path,
        int expandedThisTick,
        int totalExpanded,
        String detail,
        boolean partial
) {

    public enum Status {
        RUNNING,
        SUCCESS,
        FAILED
    }

    public NavigationSearchResult {
        status = Objects.requireNonNull(status, "status");
        path = path == null ? List.of() : List.copyOf(path);
        detail = detail == null ? "" : detail;
    }

    public static NavigationSearchResult running(int expanded, int total) {
        return new NavigationSearchResult(Status.RUNNING, List.of(), expanded, total, "", false);
    }

    public static NavigationSearchResult success(List<NavigationStep> path, int expanded, int total) {
        return new NavigationSearchResult(Status.SUCCESS, path, expanded, total,
                "path=" + path.size() + " waypoints", false);
    }

    public static NavigationSearchResult partial(List<NavigationStep> path, int expanded, int total) {
        return new NavigationSearchResult(Status.SUCCESS, path, expanded, total,
                "partial path=" + path.size() + " waypoints", true);
    }

    public static NavigationSearchResult failed(String detail, int expanded, int total) {
        return new NavigationSearchResult(Status.FAILED, List.of(), expanded, total, detail, false);
    }
}
