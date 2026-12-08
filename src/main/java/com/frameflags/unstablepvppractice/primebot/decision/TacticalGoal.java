package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * One scorable tactical option.
 *
 * <p>Implementations must be pure: same context in, same score out, no world
 * access, no mutation, no allocation-heavy work. Goals return a raw utility in
 * {@code [0, 1]}; weighting happens in {@link UtilityEngine}.
 */
public interface TacticalGoal {

    /** Stable identity used for weights, snapshots and plans. */
    GoalType type();

    /**
     * Scores this goal's utility for the given context.
     *
     * @return raw utility in {@code [0, 1]}; 0 means "not applicable"
     */
    double evaluate(GoalContext context);
}
