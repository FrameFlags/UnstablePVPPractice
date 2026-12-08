package com.frameflags.unstablepvppractice.primebot.decision;

import com.frameflags.unstablepvppractice.primebot.decision.goal.EmergencySurvivalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.ExplosiveAssaultGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.LootEconomyGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.MaceDiveGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.MeleeEngageGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.PursuitGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.RangedSuppressionGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.ShieldBreakGoal;
import com.frameflags.unstablepvppractice.primebot.decision.goal.SustainGoal;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Scores every registered goal against one context and ranks the results.
 *
 * <p>This is the replacement for a priority ladder: instead of a chain of
 * {@code if (danger) else if (hungry) else if ...}, every option is a data
 * row scored independently, then sorted. Adding a behavior means adding a
 * goal to the list, not editing control flow.
 *
 * <p>Deterministic by construction: iteration order is the goal list order
 * and ties break on enum ordinal, so identical contexts produce identical
 * rankings. The one deliberate exception is a profile with
 * {@link PlaystyleProfile#scoreJitter()} above zero: preference goals get a
 * seeded multiplier that is stable for {@link #JITTER_WINDOW_TICKS} ticks.
 * Safety goals are exempt, and the seed is per bot, so two bots with the same
 * profile do not move in lockstep.
 */
public final class UtilityEngine {

    /** Ticks a jitter draw is held. 8 ticks is 0.4 s at 20 TPS. */
    public static final int JITTER_WINDOW_TICKS = 8;

    /**
     * Goals a random roll must never touch. Choosing not to heal or not to
     * escape lava is not a personality.
     */
    private static final Set<GoalType> JITTER_EXEMPT =
            EnumSet.of(GoalType.EMERGENCY_SURVIVAL, GoalType.SUSTAIN);

    private final List<TacticalGoal> goals;

    /**
     * @param goals scorable goals in evaluation order; may include IDLE-less
     *              subsets for tests
     */
    public UtilityEngine(List<TacticalGoal> goals) {
        this.goals = List.copyOf(goals);
    }

    /** The full production goal set. */
    public static UtilityEngine defaults() {
        return new UtilityEngine(List.of(
            new EmergencySurvivalGoal(),
            new SustainGoal(),
            new MeleeEngageGoal(),
            new PursuitGoal(),
            new ShieldBreakGoal(),
            new RangedSuppressionGoal(),
            new MaceDiveGoal(),
            new ExplosiveAssaultGoal(),
            new LootEconomyGoal()));
    }

    /**
     * Scores all goals and returns the ranked evaluation list.
     *
     * @param context decision input
     * @param profile weights applied to every raw score
     * @return immutable list sorted by weighted score descending
     */
    public List<GoalEvaluation> evaluate(GoalContext context, PlaystyleProfile profile) {
        return evaluate(context, profile, 0L);
    }

    /**
     * Scores all goals with a per-bot jitter seed.
     *
     * @param context decision input
     * @param profile weights, hysteresis and jitter amount
     * @param seed    stable per-bot seed; two bots with the same profile should
     *                pass different seeds or they will jitter in lockstep
     * @return immutable list sorted by weighted score descending
     */
    public List<GoalEvaluation> evaluate(GoalContext context,
                                         PlaystyleProfile profile,
                                         long seed) {
        List<GoalEvaluation> evaluations = new ArrayList<>(goals.size());
        for (TacticalGoal goal : goals) {
            double raw = UtilityCurve.clamp01(goal.evaluate(context));
            double weighted = raw * profile.weight(goal.type());
            if (!JITTER_EXEMPT.contains(goal.type())) {
                weighted *= jitterMultiplier(
                        goal.type(), context.tick(), seed, profile.scoreJitter());
            }
            evaluations.add(new GoalEvaluation(goal.type(), raw, weighted));
        }
        evaluations.sort(GoalEvaluation.BY_WEIGHTED_DESC);
        return List.copyOf(evaluations);
    }

    /**
     * Deterministic multiplier in {@code [1 - amount, 1 + amount]}.
     *
     * <p>The draw is held for {@link #JITTER_WINDOW_TICKS} ticks. A per-tick
     * roll would fight {@code GoalSelector}'s hysteresis and make the bot
     * stutter between near-equal goals; a 0.4 s mood window reads as an
     * opponent changing its mind, not a broken selector.
     */
    static double jitterMultiplier(GoalType type, long tick, long seed, double amount) {
        if (amount <= 0.0) {
            return 1.0;
        }
        long window = Math.floorDiv(tick, JITTER_WINDOW_TICKS);
        long hash = seed
                ^ (window * 0x9E3779B97F4A7C15L)
                ^ ((type.ordinal() + 1L) * 0xBF58476D1CE4E5B9L);
        hash ^= hash >>> 30;
        hash *= 0xBF58476D1CE4E5B9L;
        hash ^= hash >>> 27;
        hash *= 0x94D049BB133111EBL;
        hash ^= hash >>> 31;
        double unit = (hash >>> 11) * 0x1.0p-53;
        return 1.0 + (unit * 2.0 - 1.0) * amount;
    }

    /** Registered goals in evaluation order. */
    public List<TacticalGoal> goals() {
        return goals;
    }
}
