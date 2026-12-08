package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.List;
import java.util.Locale;

/**
 * Immutable record of one decision pass: what was scored, what won, what the
 * bot intends to do about it.
 *
 * <p>Published on the bot each tick and read by diagnostics (command output,
 * GameTests). Kept small and copy-on-write so the server thread never blocks
 * a consumer.
 *
 * @param tick            server tick this decision was made on
 * @param winner          selected goal ({@link GoalType#IDLE} when nothing scored)
 * @param plan            action plan for the winner
 * @param evaluations     every goal's score, ranked by weighted score
 * @param switched        true when the winner changed from the previous tick
 * @param computationNanos wall-clock cost of this decision pass
 */
public record DecisionSnapshot(
    long tick,
    GoalType winner,
    ActionPlan plan,
    List<GoalEvaluation> evaluations,
    boolean switched,
    long computationNanos
) {

    public DecisionSnapshot {
        winner = winner == null ? GoalType.IDLE : winner;
        plan = plan == null ? ActionPlan.IDLE : plan;
        evaluations = evaluations == null ? List.of() : List.copyOf(evaluations);
        computationNanos = Math.max(0L, computationNanos);
    }

    /** Empty snapshot published before the first decision tick. */
    public static DecisionSnapshot empty() {
        return new DecisionSnapshot(0L, GoalType.IDLE, ActionPlan.IDLE, List.of(), false, 0L);
    }

    /** True before the first decision pass has run. */
    public boolean isEmpty() {
        return tick == 0L && evaluations.isEmpty();
    }

    /** Evaluation row for the winner, or {@code null} when the winner was IDLE. */
    public GoalEvaluation winnerEvaluation() {
        for (GoalEvaluation evaluation : evaluations) {
            if (evaluation.type() == winner) return evaluation;
        }
        return null;
    }

    /** Multi-line report used by {@code /primebot decision} and diagnostics. */
    public String describe() {
        if (isEmpty()) {
            return "DECISION: no decision published yet";
        }
        StringBuilder sb = new StringBuilder(256);
        sb.append(String.format(Locale.ROOT,
            "DECISION tick=%d winner=%s switched=%s took=%.1f\u00b5s",
            tick, winner.name(), switched, computationNanos / 1000.0));
        sb.append('\n').append("plan: ").append(plan.describe());
        sb.append('\n').append("scores:");
        for (GoalEvaluation evaluation : evaluations) {
            if (evaluation.weightedScore() <= 0.0) continue;
            sb.append(String.format(Locale.ROOT, "%n  %-20s %.3f  (raw %.3f)",
                evaluation.type().name(), evaluation.weightedScore(), evaluation.score()));
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "DecisionSnapshot{tick=" + tick + ", winner=" + winner
            + ", switched=" + switched + ", evaluations=" + evaluations.size() + '}';
    }
}
