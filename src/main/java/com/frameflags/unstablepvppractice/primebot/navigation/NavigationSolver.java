package com.frameflags.unstablepvppractice.primebot.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Incremental 3D A* over {@link NavigationWorld} cells.
 *
 * <p>One instance owns one search. {@link #reset} starts a new search and
 * {@link #advance} expands at most the configured node budget, resuming from
 * the open set on the next call. A finished search caches its result, so a
 * controller can keep calling {@code advance} without redoing the work.
 *
 * <p>The pure package contract is enforced by keeping every dependency here
 * primitive: cells are {@link NavCell}, keys are packed longs, and the world
 * is the five-value {@link NavigationWorld} interface. No Minecraft type
 * appears in this file.
 *
 * <h2>Heuristic</h2>
 * <p>The heuristic is {@code 0.45 × Euclidean}. The factor must stay below the
 * cheapest edge cost per unit of distance in the model, which is a ladder-down
 * edge at 0.5 per block. A larger factor (a plain Euclidean 1.0, or the 0.8 that
 * would fit step-up and ladder-up alone) overestimates descent edges, makes the
 * heuristic inadmissible and can return a route that is not cheapest. 0.45 keeps
 * the search directed without lying about drops.
 *
 * <h2>Determinism</h2>
 * <p>Ties on {@code f} break by insertion sequence, and neighbour generation
 * uses a fixed direction order. Two runs over the same world produce the same
 * path.
 */
public final class NavigationSolver {

    private static final double EPSILON = 1.0e-9;
    private static final double HEURISTIC_SCALE = 0.45;

    private static final int[][] DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private static final class Node {
        final NavCell cell;
        final double g;
        final double f;
        final long sequence;

        Node(NavCell cell, double g, double f, long sequence) {
            this.cell = cell;
            this.g = g;
            this.f = f;
            this.sequence = sequence;
        }
    }

    private static final Comparator<Node> ORDER = (a, b) -> {
        int byScore = Double.compare(a.f, b.f);
        return byScore != 0 ? byScore : Long.compare(a.sequence, b.sequence);
    };

    private final NavigationConfig config;
    private final PriorityQueue<Node> open = new PriorityQueue<>(ORDER);
    private final Map<Long, Double> gScore = new HashMap<>();
    private final Map<Long, NavigationStep> edgeTo = new HashMap<>();
    private final Set<Long> closed = new HashSet<>();

    private NavCell start;
    private NavCell goal;
    private boolean initialized;
    private long sequence;
    private int totalExpanded;
    private List<NavigationStep> solvedPath;
    private boolean solvedPartial;
    private boolean failed;
    private String failure;
    private boolean unknownSeen;
    private NavCell bestCell;
    private double bestDistance = Double.MAX_VALUE;

    public NavigationSolver(NavigationConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    public static NavigationSolver withDefaults() {
        return new NavigationSolver(NavigationConfig.defaults());
    }

    /**
     * Starts a fresh search. Any previous state is discarded.
     */
    public void reset(NavCell start, NavCell goal) {
        this.start = Objects.requireNonNull(start, "start");
        this.goal = Objects.requireNonNull(goal, "goal");
        open.clear();
        gScore.clear();
        edgeTo.clear();
        closed.clear();
        sequence = 0L;
        totalExpanded = 0;
        solvedPath = null;
        solvedPartial = false;
        failed = false;
        failure = null;
        unknownSeen = false;
        bestCell = null;
        bestDistance = Double.MAX_VALUE;
        initialized = true;

        gScore.put(start.key(), 0.0);
        open.add(new Node(start, 0.0, heuristic(start), sequence++));
    }

    /**
     * Expands at most {@code budget} nodes.
     *
     * @param world  cell view for this tick
     * @param budget maximum expansions for this call; must be positive
     * @return running, success, or failed
     */
    public NavigationSearchResult advance(NavigationWorld world, int budget) {
        Objects.requireNonNull(world, "world");
        if (!initialized) {
            throw new IllegalStateException("reset(start, goal) must be called first");
        }
        if (solvedPath != null) {
            return solvedPartial
                    ? NavigationSearchResult.partial(solvedPath, 0, totalExpanded)
                    : NavigationSearchResult.success(solvedPath, 0, totalExpanded);
        }
        if (failed) {
            return NavigationSearchResult.failed(failure, 0, totalExpanded);
        }

        int allowed = Math.max(1, budget);
        int processed = 0;
        while (processed < allowed) {
            Node node = open.poll();
            processed++;
            if (node == null) {
                if (unknownSeen && bestCell != null && !bestCell.equals(start)) {
                    return buildPath(bestCell, processed, true);
                }
                failed = true;
                failure = "open set exhausted after " + totalExpanded + " expansions";
                return NavigationSearchResult.failed(failure, processed, totalExpanded);
            }

            long key = node.cell.key();
            if (closed.contains(key)) continue;

            Double known = gScore.get(key);
            if (known == null || node.g > known + EPSILON) continue;

            // Tolerance is horizontal only. A cell one block above the goal is
            // the same distance as one beside it, but arrived-only ends a route
            // on real arrival: a vertical goal accepted a cell short never
            // arrives, so the controller would hover there and float back up.
            if (node.cell.y() == goal.y()
                    && node.cell.distanceTo(goal) <= config.goalTolerance()) {
                return buildPath(node.cell, processed, false);
            }

            closed.add(key);
            totalExpanded++;
            trackBest(node.cell);

            if (totalExpanded >= config.maxExpansions()) {
                failed = true;
                failure = "expansion cap reached (" + config.maxExpansions() + ")";
                return NavigationSearchResult.failed(failure, processed, totalExpanded);
            }

            expand(world, node.cell, node.g);
        }

        return NavigationSearchResult.running(processed, totalExpanded);
    }

    private void expand(NavigationWorld world, NavCell from, double g) {
        byte fromKind = probe(world, from.x(), from.y(), from.z());

        if (NavigationWorld.climbable(fromKind)) {
            climb(world, from, g, 1, 0.8);
            climb(world, from, g, -1, 0.5);
        }
        if (NavigationWorld.water(fromKind)) {
            swimVertically(world, from, g, 1, 1.0);
            swimVertically(world, from, g, -1, 0.7);
        }

        for (int[] direction : DIRECTIONS) {
            int dx = direction[0];
            int dz = direction[1];
            boolean diagonal = dx != 0 && dz != 0;

            if (diagonal && !diagonalClear(world, from, dx, dz)) {
                continue;
            }

            NavCell target = new NavCell(from.x() + dx, from.y(), from.z() + dz);
            if (!withinBounds(target)) continue;

            byte targetKind = probe(world, target.x(), target.y(), target.z());
            double stepCost = diagonal ? Math.sqrt(2.0) : 1.0;

            if (NavigationWorld.passable(targetKind)) {
                if (NavigationWorld.water(targetKind)) {
                    if (world.hasHeadroom(target.x(), target.y(), target.z())) {
                        relax(from, target, NavMove.SWIM, false,
                                diagonal ? 2.2 : 1.6, g);
                    }
                    continue;
                }

                if (NavigationWorld.water(fromKind)) {
                    // Leaving water is a climb-out, not a free horizontal swim.
                    // Without a floor the bot would step out into the air and
                    // fall; a drop out of water is not a move this phase uses.
                    if (world.hasFloor(target.x(), target.y(), target.z())
                            && world.hasHeadroom(target.x(), target.y(), target.z())) {
                        relax(from, target, NavMove.SWIM, false,
                                diagonal ? 2.2 : 1.6, g);
                    }
                    continue;
                }

                if (world.hasFloor(target.x(), target.y(), target.z())
                        && world.hasHeadroom(target.x(), target.y(), target.z())) {
                    relax(from, target, diagonal ? NavMove.DIAGONAL : NavMove.WALK,
                            false, stepCost, g);
                    continue;
                }

                if (!world.hasHeadroom(target.x(), target.y(), target.z())) {
                    continue;
                }
                drop(world, target, from, g, stepCost);
                gapJump(world, from, dx, dz, g, stepCost);
            } else if (NavigationWorld.solid(targetKind)) {
                NavCell top = new NavCell(target.x(), target.y() + 1, target.z());
                if (withinBounds(top)
                        && NavigationWorld.passable(probe(world, top.x(), top.y(), top.z()))
                        && world.hasHeadroom(top.x(), top.y(), top.z())) {
                    relax(from, top, NavMove.STEP_UP, true,
                            diagonal ? 1.8 : 1.3, g);
                }
            }
        }
    }

    /**
     * The bot is a 0.6-wide box, so a diagonal move between two solids is a
     * corner cut. Both orthogonal cells must be passable.
     */
    private boolean diagonalClear(NavigationWorld world, NavCell from, int dx, int dz) {
        byte sideX = probe(world, from.x() + dx, from.y(), from.z());
        byte sideZ = probe(world, from.x(), from.y(), from.z() + dz);
        return NavigationWorld.passable(sideX) && NavigationWorld.passable(sideZ);
    }

    private void drop(NavigationWorld world, NavCell target, NavCell from,
                      double g, double stepCost) {
        for (int depth = 1; depth <= config.maxDrop(); depth++) {
            NavCell landing = new NavCell(target.x(), target.y() - depth, target.z());
            if (!withinBounds(landing)) return;

            byte kind = probe(world, landing.x(), landing.y(), landing.z());
            if (!NavigationWorld.passable(kind)) return;
            if (!world.hasHeadroom(landing.x(), landing.y(), landing.z())) return;

            if (NavigationWorld.water(kind)) {
                relax(from, landing, NavMove.DROP, false,
                        stepCost + 0.2 * depth, g);
                return;
            }
            if (world.hasFloor(landing.x(), landing.y(), landing.z())) {
                relax(from, landing, NavMove.DROP, false,
                        stepCost + 0.4 * depth, g);
                return;
            }
        }
    }

    private void gapJump(NavigationWorld world, NavCell from, int dx, int dz,
                         double g, double stepCost) {
        for (int gap = 1; gap <= config.maxGap(); gap++) {
            boolean clear = true;
            for (int offset = 1; offset <= gap; offset++) {
                NavCell intermediate = new NavCell(
                        from.x() + dx * offset, from.y(), from.z() + dz * offset);
                if (!withinBounds(intermediate)) {
                    return;
                }
                if (!NavigationWorld.passable(probe(world,
                        intermediate.x(), intermediate.y(), intermediate.z()))
                        || !world.hasHeadroom(intermediate.x(), intermediate.y(), intermediate.z())
                        || world.hasFloor(intermediate.x(), intermediate.y(), intermediate.z())) {
                    clear = false;
                    break;
                }
            }
            if (!clear) return;

            int landingOffset = gap + 1;
            NavCell landing = new NavCell(
                    from.x() + dx * landingOffset, from.y(), from.z() + dz * landingOffset);
            if (!withinBounds(landing)) return;

            byte kind = probe(world, landing.x(), landing.y(), landing.z());
            boolean safeLanding = NavigationWorld.passable(kind)
                    && world.hasHeadroom(landing.x(), landing.y(), landing.z())
                    && (world.hasFloor(landing.x(), landing.y(), landing.z())
                        || NavigationWorld.water(kind));
            if (safeLanding) {
                relax(from, landing, NavMove.JUMP_GAP, true,
                        stepCost * landingOffset + 0.3, g);
                return;
            }
        }
    }

    private void climb(NavigationWorld world, NavCell from, double g, int dy, double cost) {
        NavCell target = new NavCell(from.x(), from.y() + dy, from.z());
        if (!withinBounds(target)) return;
        byte kind = probe(world, target.x(), target.y(), target.z());
        if (!NavigationWorld.passable(kind) || !NavigationWorld.climbable(kind)) return;
        if (!world.hasHeadroom(target.x(), target.y(), target.z())) return;
        relax(from, target, NavMove.CLIMB, false, cost, g);
    }

    private void swimVertically(NavigationWorld world, NavCell from, double g,
                                int dy, double cost) {
        NavCell target = new NavCell(from.x(), from.y() + dy, from.z());
        if (!withinBounds(target)) return;
        byte kind = probe(world, target.x(), target.y(), target.z());
        if (!NavigationWorld.water(kind)) return;
        if (!world.hasHeadroom(target.x(), target.y(), target.z())) return;
        relax(from, target, NavMove.SWIM, false, cost, g);
    }

    private void relax(NavCell from, NavCell to, NavMove move, boolean requiresJump,
                       double cost, double g) {
        if (!withinBounds(to)) return;
        long key = to.key();
        if (closed.contains(key)) return;

        double candidate = g + cost;
        Double previous = gScore.get(key);
        if (previous != null && previous <= candidate + EPSILON) {
            return;
        }

        gScore.put(key, candidate);
        edgeTo.put(key, new NavigationStep(from, to, move, requiresJump, cost));
        open.add(new Node(to, candidate, candidate + heuristic(to), sequence++));
    }

    private NavigationSearchResult buildPath(NavCell end, int expanded, boolean partial) {
        List<NavigationStep> reversed = new ArrayList<>();
        NavCell current = end;
        int guard = 0;

        while (!current.equals(start)) {
            NavigationStep step = edgeTo.get(current.key());
            if (step == null || ++guard > config.maxExpansions()) {
                failed = true;
                failure = "broken came-from chain at " + current;
                return NavigationSearchResult.failed(failure, expanded, totalExpanded);
            }
            reversed.add(step);
            current = step.from();
        }

        Collections.reverse(reversed);
        solvedPath = NavigationPath.smooth(reversed);
        solvedPartial = partial;
        return partial
                ? NavigationSearchResult.partial(solvedPath, expanded, totalExpanded)
                : NavigationSearchResult.success(solvedPath, expanded, totalExpanded);
    }

    /**
     * Reads a cell and remembers whether the frontier touched unloaded
     * terrain. The flag only matters once the open set runs dry: a partial
     * path is excused only when the search was cut off by missing chunks,
     * not when it genuinely explored the whole loaded area.
     */
    private byte probe(NavigationWorld world, int x, int y, int z) {
        byte kind = world.kind(x, y, z);
        if (kind == NavigationWorld.UNKNOWN) {
            unknownSeen = true;
        }
        return kind;
    }

    /** Tracks the expanded cell closest to the goal for the partial fallback. */
    private void trackBest(NavCell cell) {
        double distance = cell.distanceTo(goal);
        if (distance < bestDistance) {
            bestDistance = distance;
            bestCell = cell;
        }
    }

    private double heuristic(NavCell cell) {
        return HEURISTIC_SCALE * cell.distanceTo(goal);
    }

    private boolean withinBounds(NavCell cell) {
        // The destination cell is always part of the search space. A sub-goal
        // projected onto the window edge can be snapped a couple of blocks
        // outward by the controller, and failing the whole route for that would
        // be a self-inflicted dead end.
        if (cell.equals(goal)) return true;
        return Math.abs(cell.x() - start.x()) <= config.horizontalRadius()
                && Math.abs(cell.z() - start.z()) <= config.horizontalRadius()
                && Math.abs(cell.y() - start.y()) <= config.verticalRadius();
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public NavigationConfig getConfig() {
        return config;
    }

    public NavCell getStart() {
        return start;
    }

    public NavCell getGoal() {
        return goal;
    }

    public int getTotalExpanded() {
        return totalExpanded;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public boolean isSolved() {
        return solvedPath != null;
    }

    public boolean isFailed() {
        return failed;
    }

    public String getFailure() {
        return failure;
    }
}
