package com.frameflags.unstablepvppractice.primebot.navigation;

import java.util.ArrayList;
import java.util.List;

/**
 * Path shaping helpers.
 *
 * <p>Raw reconstruction emits one step per cell. Following every cell wastes
 * look targets and makes the controller stutter, so collinear walk, diagonal
 * and swim steps are merged into runs. Moves whose takeoff cell matters
 * (step-up, gap jump, drop, climb) are never merged.
 */
public final class NavigationPath {

    private NavigationPath() {
    }

    /**
     * Merges consecutive smoothable steps that share a direction.
     *
     * @param raw cell-to-cell steps in travel order
     * @return the compressed run list, in travel order
     */
    public static List<NavigationStep> smooth(List<NavigationStep> raw) {
        if (raw == null || raw.isEmpty()) return List.of();

        List<NavigationStep> out = new ArrayList<>(raw.size());
        NavigationStep run = null;
        for (NavigationStep step : raw) {
            if (run != null
                    && run.move() == step.move()
                    && run.move().smoothable()
                    && run.requiresJump() == step.requiresJump()
                    && run.dx() == step.dx()
                    && run.dz() == step.dz()
                    && run.to().equals(step.from())) {
                run = new NavigationStep(run.from(), step.to(), run.move(),
                        run.requiresJump(), run.cost() + step.cost());
            } else {
                if (run != null) out.add(run);
                run = step;
            }
        }
        if (run != null) out.add(run);
        return List.copyOf(out);
    }

    /** Sum of the step costs. */
    public static double length(List<NavigationStep> steps) {
        double total = 0.0;
        for (NavigationStep step : steps) total += step.cost();
        return total;
    }

    /** True when any step needs a jump. */
    public static boolean requiresJump(List<NavigationStep> steps) {
        for (NavigationStep step : steps) {
            if (step.requiresJump()) return true;
        }
        return false;
    }

    /** Number of steps that need a jump. */
    public static int jumpCount(List<NavigationStep> steps) {
        int count = 0;
        for (NavigationStep step : steps) {
            if (step.requiresJump()) count++;
        }
        return count;
    }

    /** Number of horizontal blocks covered by the runs. */
    public static double horizontalLength(List<NavigationStep> steps) {
        double total = 0.0;
        for (NavigationStep step : steps) {
            double dx = step.to().x() - step.from().x();
            double dz = step.to().z() - step.from().z();
            total += Math.sqrt(dx * dx + dz * dz);
        }
        return total;
    }
}
