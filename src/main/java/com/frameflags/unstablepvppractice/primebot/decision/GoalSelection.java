package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * Outcome of one selector pass.
 *
 * @param goal          selected goal ({@link GoalType#IDLE} when inactive)
 * @param score         raw utility of the selection
 * @param weightedScore weighted utility of the selection
 * @param switched      true when the selection differs from the previous tick's goal
 */
public record GoalSelection(GoalType goal, double score, double weightedScore, boolean switched) {

    public GoalSelection {
        goal = goal == null ? GoalType.IDLE : goal;
        score = UtilityCurve.clamp01(score);
        weightedScore = Double.isNaN(weightedScore) ? 0.0 : Math.max(0.0, weightedScore);
    }
}
