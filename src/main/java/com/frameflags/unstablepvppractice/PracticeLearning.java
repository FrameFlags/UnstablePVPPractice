package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded, persistent lessons extracted from recorded fights.
 *
 * <p>Two kinds of knowledge are kept, in order of usefulness:
 * <ol>
 *   <li>tactical thresholds (when the human retreats, when they heal), blended
 *       with an exponential moving average so one lucky fight cannot swing
 *       them;</li>
 *   <li>small residual goal-score multipliers, kept as a secondary layer.</li>
 * </ol>
 * Everything is clamped: this can bias the bots, never break them.
 */
public final class PracticeLearning {
    public static final double DEFAULT_PEARL_RETREAT_HEALTH = 14.0;
    public static final double DEFAULT_CONSUME_HEALTH = 10.0;
    public static final double MIN_HEALTH = 4.0;
    public static final double MAX_HEALTH = 20.0;
    public static final double EMA_ALPHA = 0.35;
    public static final double MIN_GOAL_MULTIPLIER = 0.85;
    public static final double MAX_GOAL_MULTIPLIER = 1.25;
    public static final double MAX_GOAL_STEP = 0.05;

    public static final String KEY_PEARL_HEALTH = "pearl_retreat_health";
    public static final String KEY_CONSUME_HEALTH = "consume_health";
    public static final String GOAL_PREFIX = "goal.";

    private static double pearlRetreatHealth = DEFAULT_PEARL_RETREAT_HEALTH;
    private static double consumeHealth = DEFAULT_CONSUME_HEALTH;
    private static final Map<GoalType, Double> GOAL_MULTIPLIERS = new EnumMap<>(GoalType.class);

    private PracticeLearning() {
    }

    public static synchronized double pearlRetreatHealth() {
        return pearlRetreatHealth;
    }

    public static synchronized double consumeHealth() {
        return consumeHealth;
    }

    public static synchronized double multiplier(GoalType type) {
        return type == null ? 1.0 : GOAL_MULTIPLIERS.getOrDefault(type, 1.0);
    }

    /** Applies one analysis result; returns true when something changed. */
    public static synchronized boolean apply(FightAnalyzer.Result result) {
        if (result == null) {
            return false;
        }
        boolean changed = false;
        for (FightAnalyzer.Proposal proposal : result.proposals()) {
            switch (proposal.parameter()) {
                case KEY_PEARL_HEALTH -> {
                    pearlRetreatHealth = blend(pearlRetreatHealth, proposal.value());
                    changed = true;
                }
                case KEY_CONSUME_HEALTH -> {
                    consumeHealth = blend(consumeHealth, proposal.value());
                    changed = true;
                }
                default -> {
                }
            }
        }
        for (Map.Entry<GoalType, Double> entry : result.goalSteps().entrySet()) {
            double step = Math.max(-MAX_GOAL_STEP, Math.min(MAX_GOAL_STEP, entry.getValue()));
            if (step == 0.0) {
                continue;
            }
            double current = GOAL_MULTIPLIERS.getOrDefault(entry.getKey(), 1.0);
            GOAL_MULTIPLIERS.put(entry.getKey(), clamp(
                    current + step, MIN_GOAL_MULTIPLIER, MAX_GOAL_MULTIPLIER));
            changed = true;
        }
        return changed;
    }

    private static double blend(double current, double observed) {
        return clamp(current + (observed - current) * EMA_ALPHA, MIN_HEALTH, MAX_HEALTH);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Flat snapshot for the JSON store. */
    public static synchronized Map<String, Double> snapshot() {
        Map<String, Double> out = new LinkedHashMap<>();
        out.put(KEY_PEARL_HEALTH, pearlRetreatHealth);
        out.put(KEY_CONSUME_HEALTH, consumeHealth);
        for (Map.Entry<GoalType, Double> entry : GOAL_MULTIPLIERS.entrySet()) {
            out.put(GOAL_PREFIX + entry.getKey().name(), entry.getValue());
        }
        return out;
    }

    public static synchronized void load(Map<String, Double> values) {
        reset();
        if (values == null) {
            return;
        }
        Double pearl = values.get(KEY_PEARL_HEALTH);
        if (pearl != null) {
            pearlRetreatHealth = clamp(pearl, MIN_HEALTH, MAX_HEALTH);
        }
        Double consume = values.get(KEY_CONSUME_HEALTH);
        if (consume != null) {
            consumeHealth = clamp(consume, MIN_HEALTH, MAX_HEALTH);
        }
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            if (!entry.getKey().startsWith(GOAL_PREFIX) || entry.getValue() == null) {
                continue;
            }
            try {
                GoalType type = GoalType.valueOf(entry.getKey().substring(GOAL_PREFIX.length()));
                GOAL_MULTIPLIERS.put(type, clamp(entry.getValue(),
                        MIN_GOAL_MULTIPLIER, MAX_GOAL_MULTIPLIER));
            } catch (IllegalArgumentException ignored) {
                // Unknown goal name from an older file: keep loading the rest.
            }
        }
    }

    public static synchronized void reset() {
        pearlRetreatHealth = DEFAULT_PEARL_RETREAT_HEALTH;
        consumeHealth = DEFAULT_CONSUME_HEALTH;
        GOAL_MULTIPLIERS.clear();
    }
}
