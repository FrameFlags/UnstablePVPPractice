package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Pure geometry for leaving a charged respawn anchor's blast radius.
 *
 * <p>The rule is deliberately one-dimensional: pick the horizontal direction
 * from the anchor through the bot, then step {@code distance} blocks further
 * along it. That is the shortest run that adds the most clearance, and it needs
 * no world reads, so the whole decision is unit-testable.
 *
 * <p>Vertical is passed through unchanged. Snapping the result onto standable
 * ground is the controller's job: this class never sees the world. A bot
 * standing exactly over the anchor has no away direction, so {@code +X} is the
 * deterministic fallback rather than a zero vector.
 */
public final class BlastFleeSolver {

    /**
     * Inputs are primitives on purpose: the solver sits in the navigation
     * package and must stay free of Minecraft types.
     *
     * @param distance horizontal distance from the anchor to the destination
     */
    public record FleeFacts(
        double x, double y, double z,
        double anchorX, double anchorY, double anchorZ,
        double distance
    ) {}

    /** {@code flee=false} means there is nothing to run from. */
    public record FleePlan(boolean flee, double x, double y, double z) {
        public static final FleePlan NONE = new FleePlan(false, 0.0, 0.0, 0.0);
    }

    /**
     * Standoff for a retreat that has to cover ground. The raw geometry puts
     * the goal at {@code desired} from the threat, so a bot already 7.6 blocks
     * out with an 8-block bubble gets a goal 0.4 blocks away. That goal falls
     * inside navigation's arrival radius: the search succeeds with an empty
     * path and the body never moves. Demanding a minimum step puts the goal in
     * another cell and makes the retreat real.
     */
    public static double retreatDistance(double desired, double current, double minimumStep) {
        return Math.max(desired, current + minimumStep);
    }

    public FleePlan solve(FleeFacts facts) {
        if (facts == null || !Double.isFinite(facts.distance()) || facts.distance() <= 0.0) {
            return FleePlan.NONE;
        }

        double dx = facts.x() - facts.anchorX();
        double dz = facts.z() - facts.anchorZ();
        double length = Math.hypot(dx, dz);
        if (length < 1.0e-4) {
            dx = 1.0;
            dz = 0.0;
            length = 1.0;
        }

        double goalX = facts.anchorX() + dx / length * facts.distance();
        double goalZ = facts.anchorZ() + dz / length * facts.distance();
        return new FleePlan(true, goalX, facts.y(), goalZ);
    }
}
