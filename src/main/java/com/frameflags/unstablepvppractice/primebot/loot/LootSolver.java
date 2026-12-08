package com.frameflags.unstablepvppractice.primebot.loot;

/**
 * Ranks dropped items and applies the hysteresis that stops the bot from
 * flip-flopping between two equally good drops.
 *
 * <p>Pure arithmetic over primitives: the controller has already resolved
 * entities, filtered pickup delays and capped the candidate list, so every
 * branch here is a unit-test row.
 *
 * <p>Score is {@code value / (1 + distance)}. Distance in the denominator
 * (rather than subtracted from the value) keeps a far weapon ahead of a near
 * stick while never letting distance alone dominate: the score is bounded by
 * the item's value.
 */
public final class LootSolver {

    /** Matches {@code GoalContextFactory.LOOT_SCAN_RADIUS}; the goal and the executor must agree. */
    public static final double MAX_RADIUS = 12.0;
    /** Inside vanilla pickup reach; planning a walk to it would be churn. */
    public static final double PICKUP_RADIUS = 0.9;
    /** A challenger must beat the current target by this fraction of its score. */
    public static final double KEEP_MARGIN = 0.10;

    /**
     * Chooses the drop to walk to.
     *
     * @param facts    current candidates, pre-filtered by the controller
     * @param previous last tick's plan, or {@code null}
     * @return the chosen plan, never {@code null}
     */
    public LootPlan choose(LootFacts facts, LootPlan previous) {
        if (facts == null || !facts.hasInventoryRoom() || facts.candidates().isEmpty()) {
            return LootPlan.NONE;
        }

        LootFacts.Candidate best = null;
        double bestScore = 0.0;
        for (LootFacts.Candidate candidate : facts.candidates()) {
            if (!eligible(candidate)) continue;
            double score = score(candidate);
            if (best == null
                    || score > bestScore
                    || (score == bestScore && candidate.entityId() < best.entityId())) {
                best = candidate;
                bestScore = score;
            }
        }
        if (best == null) return LootPlan.NONE;

        if (previous != null && previous.active() && previous.entityId() != best.entityId()) {
            LootFacts.Candidate current = find(facts, previous.entityId());
            if (current != null && eligible(current)) {
                double currentScore = score(current);
                if (bestScore <= currentScore * (1.0 + KEEP_MARGIN)) {
                    best = current;
                    bestScore = currentScore;
                }
            }
        }

        return LootPlan.target(best.entityId(), best.x(), best.y(), best.z(),
                best.distance(), best.value());
    }

    /** Value per block of walk, bounded by the item's value. */
    public static double score(LootFacts.Candidate candidate) {
        if (candidate == null) return 0.0;
        return candidate.value() / (1.0 + Math.max(0.0, candidate.distance()));
    }

    private static boolean eligible(LootFacts.Candidate candidate) {
        return candidate.distance() > PICKUP_RADIUS
                && candidate.distance() <= MAX_RADIUS;
    }

    private static LootFacts.Candidate find(LootFacts facts, int entityId) {
        for (LootFacts.Candidate candidate : facts.candidates()) {
            if (candidate.entityId() == entityId) return candidate;
        }
        return null;
    }
}
