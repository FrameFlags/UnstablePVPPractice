package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.List;

/**
 * Facade owning one bot's decision state.
 *
 * <p>Per tick: score all goals, select one with hysteresis, map it to an
 * action plan, publish an immutable snapshot. Owns only three pieces of
 * state — the goal currently committed to, the last published snapshot, and
 * rolling cost counters for diagnostics.
 *
 * <p>Thread model follows {@code PerceptionEngine}: {@link #tick} runs on the
 * server thread; the snapshot fields are volatile so command handlers and
 * tests can read them from anywhere.
 */
public final class DecisionEngine {

    private final UtilityEngine utility;
    private final GoalSelector selector;
    private final PlaystyleProfile profile;
    private final long jitterSeed;

    private volatile DecisionSnapshot snapshot = DecisionSnapshot.empty();
    private GoalType currentGoal = GoalType.IDLE;
    private long lastDecisionNanos;
    private long totalDecisionNanos;
    private long decisionTicks;

    /** Production engine: default goals, default profile. */
    public DecisionEngine() {
        this(UtilityEngine.defaults(), new GoalSelector(), PlaystyleProfile.defaults());
    }

    /**
     * @param utility  goal set to score
     * @param selector ranking-to-selection policy
     * @param profile  weights + hysteresis
     */
    public DecisionEngine(UtilityEngine utility, GoalSelector selector, PlaystyleProfile profile) {
        this(utility, selector, profile, 0L);
    }

    /**
     * @param utility    goal set to score
     * @param selector   ranking-to-selection policy
     * @param profile    weights + hysteresis
     * @param jitterSeed stable per-bot seed for {@link PlaystyleProfile#scoreJitter()};
     *                   pass a UUID-derived value so two bots with the same
     *                   profile do not jitter in lockstep
     */
    public DecisionEngine(UtilityEngine utility,
                          GoalSelector selector,
                          PlaystyleProfile profile,
                          long jitterSeed) {
        this.utility = utility;
        this.selector = selector;
        this.profile = profile;
        this.jitterSeed = jitterSeed;
    }

    /**
     * Runs one decision pass and publishes the snapshot.
     *
     * @param context immutable context built from this tick's perception
     * @return the published snapshot
     */
    public DecisionSnapshot tick(GoalContext context) {
        long start = System.nanoTime();

        List<GoalEvaluation> evaluations = utility.evaluate(context, profile, jitterSeed);
        // The ranking keeps every row for diagnostics; only goals with a controller
        // behind them are allowed to win. See ExecutionCoverage.
        GoalSelection selection = selector.select(
                ExecutionCoverage.executableOnly(evaluations), currentGoal, profile);
        currentGoal = selection.goal();
        ActionPlan plan = ActionPlanner.plan(selection.goal(), context);

        long nanos = System.nanoTime() - start;
        DecisionSnapshot next = new DecisionSnapshot(
            context.tick(), selection.goal(), plan, evaluations, selection.switched(), nanos);
        this.snapshot = next;
        this.lastDecisionNanos = nanos;
        this.totalDecisionNanos += nanos;
        this.decisionTicks++;
        return next;
    }

    /** Last published snapshot, or an empty one before the first tick. */
    public DecisionSnapshot getSnapshot() {
        return snapshot;
    }

    /** Goal currently committed to, IDLE when nothing is active. */
    public GoalType getCurrentGoal() {
        return currentGoal;
    }

    /** Wall-clock nanos of the most recent decision pass. */
    public long getLastDecisionNanos() {
        return lastDecisionNanos;
    }

    /** Mean wall-clock nanos per decision pass since construction. */
    public double getAverageDecisionMicros() {
        return decisionTicks == 0 ? 0.0 : (totalDecisionNanos / (double) decisionTicks) / 1000.0;
    }

    /** Cumulative wall-clock nanos spent in decision passes. */
    public long getTotalDecisionNanos() {
        return totalDecisionNanos;
    }

    /** Number of decision passes executed. */
    public long getDecisionTicks() {
        return decisionTicks;
    }

    /** Drops commitment and snapshot — used on disconnect and respawn. */
    public void clear() {
        this.currentGoal = GoalType.IDLE;
        this.snapshot = DecisionSnapshot.empty();
    }
}
