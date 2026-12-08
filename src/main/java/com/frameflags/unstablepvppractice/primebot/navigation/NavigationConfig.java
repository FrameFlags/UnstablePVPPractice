package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Search limits for the incremental 3D A*.
 *
 * <p>Defaults are a 24-block horizontal window, a 12-block vertical window,
 * and a hard stop at 4096 expansions. The per-tick budget is 96 expansions:
 * the admissible 0.45 heuristic is weak enough that the solver expands almost
 * every cell in the sector (about 350 nodes for a 24-block strip), and the
 * Phase 10 value of 16 turned that into a 22-tick, 1.1-second freeze at the
 * start of an 80-block chase. Ninety-six finishes the same search in four
 * ticks at roughly 0.1-0.2 ms per searching tick, and searches are transient
 * rather than steady state.
 *
 * @param nodeBudget      expansions allowed per {@code advance} call
 * @param horizontalRadius Chebyshev radius of the local search box
 * @param verticalRadius  vertical radius of the local search box
 * @param maxDrop         deepest drop the planner will route through
 * @param maxGap          widest gap (in empty cells) the planner will jump
 * @param maxExpansions   hard cap for one search across all ticks
 * @param goalTolerance   Euclidean distance from the goal cell that counts as reached
 */
public record NavigationConfig(
        int nodeBudget,
        int horizontalRadius,
        int verticalRadius,
        int maxDrop,
        int maxGap,
        int maxExpansions,
        double goalTolerance
) {

    public NavigationConfig {
        if (nodeBudget <= 0) throw new IllegalArgumentException("nodeBudget must be positive");
        if (horizontalRadius <= 0) throw new IllegalArgumentException("horizontalRadius must be positive");
        if (verticalRadius <= 0) throw new IllegalArgumentException("verticalRadius must be positive");
        if (maxDrop < 0) throw new IllegalArgumentException("maxDrop must be non-negative");
        if (maxGap <= 0) throw new IllegalArgumentException("maxGap must be positive");
        if (maxExpansions < nodeBudget) {
            throw new IllegalArgumentException("maxExpansions must be at least nodeBudget");
        }
        if (!Double.isFinite(goalTolerance) || goalTolerance < 0.0) {
            throw new IllegalArgumentException("goalTolerance must be finite and non-negative");
        }
    }

    public static NavigationConfig defaults() {
        return new NavigationConfig(96, 24, 12, 3, 2, 4096, 1.25);
    }

    public NavigationConfig withNodeBudget(int budget) {
        return new NavigationConfig(budget, horizontalRadius, verticalRadius,
                maxDrop, maxGap, maxExpansions, goalTolerance);
    }

    public NavigationConfig withRadius(int horizontal, int vertical) {
        return new NavigationConfig(nodeBudget, horizontal, vertical,
                maxDrop, maxGap, maxExpansions, goalTolerance);
    }

    public NavigationConfig withDropAndGap(int drop, int gap) {
        return new NavigationConfig(nodeBudget, horizontalRadius, verticalRadius,
                drop, gap, maxExpansions, goalTolerance);
    }

    public NavigationConfig withExpansionCap(int cap) {
        return new NavigationConfig(nodeBudget, horizontalRadius, verticalRadius,
                maxDrop, maxGap, cap, goalTolerance);
    }
}
