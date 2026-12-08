package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.Comparator;

/**
 * One goal's score for one decision tick.
 *
 * @param type          which goal scored
 * @param score         raw utility in {@code [0, 1]}
 * @param weightedScore {@code score * profile weight}, then multiplied by the
 *                      profile's score jitter when the goal is not a safety
 *                      goal; the selector's ranking value
 */
public record GoalEvaluation(GoalType type, double score, double weightedScore) {

    public GoalEvaluation {
        score = UtilityCurve.clamp01(score);
        weightedScore = Double.isNaN(weightedScore) ? 0.0 : Math.max(0.0, weightedScore);
    }

    /**
     * Ranking order: highest weighted score first, ties broken by enum
     * ordinal so equal scores never flip between ticks.
     */
    public static final Comparator<GoalEvaluation> BY_WEIGHTED_DESC =
        Comparator.comparingDouble(GoalEvaluation::weightedScore).reversed()
            .thenComparingInt(e -> e.type().ordinal());
}
