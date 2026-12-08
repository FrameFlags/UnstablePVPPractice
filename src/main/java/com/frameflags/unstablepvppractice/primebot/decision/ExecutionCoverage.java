package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Which goals the execution layer can actually carry out today.
 *
 * <p>The utility engine deliberately scores the whole tactical vocabulary, so
 * the ranking stays honest about what the bot would like to do. But a goal
 * whose intent no controller consumes leaves the bot standing still while it
 * looks committed — worse than doing the second-best thing. Selection is
 * therefore filtered here, while {@link DecisionSnapshot#evaluations()} keeps
 * publishing the unfiltered ranking for diagnostics.
 *
 * <p>Adding an executor is a one-line deletion: the goal keeps its score and
 * becomes selectable again on the same tick. The set is empty as of Phase 18 -
 * every intent the utility engine scores now has a controller - but the
 * mechanism stays: it is the gate that catches the next scored-but-dead goal.
 *
 * <p>{@code EMERGENCY_SURVIVAL} maps to two intents: {@code CLUTCH}, executed
 * by {@code DefenseController}, and {@code ESCAPE_TELEPORT}, executed by
 * {@code PearlController}. Both paths have an executor, so the goal stays
 * selectable.
 */
public final class ExecutionCoverage {

    private static final Set<GoalType> WITHOUT_EXECUTOR = Set.of();

    private ExecutionCoverage() {}

    /** True when some controller acts on the intent this goal maps to. */
    public static boolean hasExecutor(GoalType goal) {
        return goal != null && !WITHOUT_EXECUTOR.contains(goal);
    }

    /**
     * The rows the selector may pick from, ranking order preserved.
     *
     * @param ranked output of {@link UtilityEngine#evaluate}
     * @return a new list without unexecutable goals; empty when nothing is left
     */
    public static List<GoalEvaluation> executableOnly(List<GoalEvaluation> ranked) {
        if (ranked == null || ranked.isEmpty()) {
            return List.of();
        }
        List<GoalEvaluation> executable = new ArrayList<>(ranked.size());
        for (GoalEvaluation evaluation : ranked) {
            if (hasExecutor(evaluation.type())) {
                executable.add(evaluation);
            }
        }
        return executable;
    }
}
