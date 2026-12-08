package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.List;

/**
 * Picks the winning goal from ranked evaluations, with hysteresis.
 *
 * <p>Stateless: the caller owns the current commitment and passes it in. The
 * rule is:
 * <ol>
 *   <li>nothing above the activity threshold -> IDLE</li>
 *   <li>if the current goal is still active and within {@code commitMargin}
 *       of the best candidate, keep it (this is what stops 10 Hz goal
 *       flip-flopping between near-equal options)</li>
 *   <li>otherwise switch to the best-ranked evaluation</li>
 * </ol>
 */
public final class GoalSelector {

    /**
     * @param evaluations ranked output of {@link UtilityEngine}
     * @param currentGoal goal committed to on the previous tick, or null
     * @param profile     weights + hysteresis settings
     * @return the selection for this tick
     */
    public GoalSelection select(List<GoalEvaluation> evaluations,
                                GoalType currentGoal,
                                PlaystyleProfile profile) {

        GoalType previous = currentGoal == null ? GoalType.IDLE : currentGoal;

        if (evaluations == null || evaluations.isEmpty()) {
            return new GoalSelection(GoalType.IDLE, 0.0, 0.0, previous != GoalType.IDLE);
        }

        GoalEvaluation best = evaluations.get(0);
        if (best.weightedScore() < profile.activityThreshold()) {
            return new GoalSelection(GoalType.IDLE, 0.0, 0.0, previous != GoalType.IDLE);
        }

        // Survival is not a preference. Hysteresis exists to stop the bot
        // dithering between near-equal plans, but a lethal fall or lava contact
        // resolved one tick later is already too late to answer, so an
        // emergency candidate wins immediately even against a committed goal.
        if (best.type() == GoalType.EMERGENCY_SURVIVAL) {
            return new GoalSelection(
                best.type(), best.score(), best.weightedScore(), previous != best.type());
        }

        if (previous != GoalType.IDLE && previous != best.type()) {
            for (GoalEvaluation evaluation : evaluations) {
                if (evaluation.type() != previous) continue;
                if (evaluation.weightedScore() >= best.weightedScore() - profile.commitMargin()) {
                    return new GoalSelection(
                        previous, evaluation.score(), evaluation.weightedScore(), false);
                }
                break;
            }
        }

        return new GoalSelection(
            best.type(), best.score(), best.weightedScore(), previous != best.type());
    }
}
