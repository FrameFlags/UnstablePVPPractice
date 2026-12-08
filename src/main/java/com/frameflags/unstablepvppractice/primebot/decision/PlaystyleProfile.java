package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.EnumMap;
import java.util.Map;

/**
 * Playstyle tuning for the decision engine: per-goal weights plus selector
 * hysteresis.
 *
 * <p>Weights bias how eagerly the bot picks a goal. The defaults encode a
 * general-purpose duelist roughly following the observed VexBot priority
 * (danger first, sustain close behind, melee as the standing trade offer,
 * shield-break and ranged as situational tools, mace/crystal as openers,
 * looting as idle filler).
 *
 * <p>{@link #commitMargin} is the anti-thrash window: the current goal is kept
 * while its weighted score is within this margin of the best candidate. Without
 * it, two goals that swap places every few ticks make the bot stutter between
 * intentions. Phase 8 will load this record from datapack JSON; goal code must
 * not depend on where the numbers came from.
 *
 * <p>{@link #scoreJitter} is the one deliberate source of ranking noise. It
 * exists for the {@code unpredictable} preset: a seeded, eight-tick-stable
 * multiplier on non-safety goals. It is not execution error (that lives in
 * {@code HumanizationSettings}); it changes which goal wins, not how well the
 * chosen one is executed.
 */
public final class PlaystyleProfile {

    /** Default sticky margin: 15% of the selector's score range. */
    public static final double DEFAULT_COMMIT_MARGIN = 0.15;

    /** Below this weighted score nothing is worth doing and the engine reports IDLE. */
    public static final double DEFAULT_ACTIVITY_THRESHOLD = 0.05;

    /**
     * Largest allowed ranking jitter. Above this a goal can swing by more than
     * half its weighted value, which reads as a broken selector rather than an
     * unpredictable opponent.
     */
    public static final double MAX_SCORE_JITTER = 0.5;

    private static final Map<GoalType, Double> DEFAULT_WEIGHTS = defaultWeights();

    private final EnumMap<GoalType, Double> weights;
    private final double commitMargin;
    private final double activityThreshold;
    private final double scoreJitter;

    private PlaystyleProfile(EnumMap<GoalType, Double> weights,
                             double commitMargin,
                             double activityThreshold,
                             double scoreJitter) {
        this.weights = weights;
        this.commitMargin = commitMargin;
        this.activityThreshold = activityThreshold;
        this.scoreJitter = scoreJitter;
    }

    /** Standard duelist profile. */
    public static PlaystyleProfile defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Weight for a goal; 1.0 when a custom profile left it unset. */
    public double weight(GoalType type) {
        Double w = weights.get(type);
        return w == null ? 1.0 : w;
    }

    /** Sticky window in weighted-score units. */
    public double commitMargin() {
        return commitMargin;
    }

    /** Minimum weighted score for a goal to count as active. */
    public double activityThreshold() {
        return activityThreshold;
    }

    /**
     * Ranking noise as a fraction of the weighted score. Zero keeps the
     * selector fully deterministic; safety goals are never jittered regardless
     * of this value (see {@code UtilityEngine}).
     */
    public double scoreJitter() {
        return scoreJitter;
    }

    private static Map<GoalType, Double> defaultWeights() {
        EnumMap<GoalType, Double> map = new EnumMap<>(GoalType.class);
        map.put(GoalType.EMERGENCY_SURVIVAL, 1.00);
        // Above melee on purpose. A hurt bot's sustain score has to clear
        // MELEE 1.00 plus the 0.15 hysteresis margin before the selector will
        // switch, so 1.35 is the floor that lets a bite start at 10 HP while
        // 11 HP still holds the trade. The finish discount in SustainGoal is
        // the one exception: a nearly-dead target outranks the heal.
        map.put(GoalType.SUSTAIN, 1.35);
        map.put(GoalType.MELEE_ENGAGE, 1.00);
        // Deliberately below every attack goal: pursuit is the fallback that
        // keeps the bot walking when nothing else can act, never a reason to
        // skip a live ranged shot, mace setup or crystal play.
        map.put(GoalType.PURSUIT, 0.60);
        map.put(GoalType.SHIELD_BREAK, 1.00);
        map.put(GoalType.RANGED_SUPPRESSION, 0.80);
        map.put(GoalType.MACE_DIVE, 0.80);
        map.put(GoalType.EXPLOSIVE_ASSAULT, 1.25);
        map.put(GoalType.LOOT_ECONOMY, 0.35);
        map.put(GoalType.IDLE, 1.00);
        return map;
    }

    /** Fluent builder; starts from the default weights. */
    public static final class Builder {

        private final EnumMap<GoalType, Double> weights = new EnumMap<>(GoalType.class);
        private double commitMargin = DEFAULT_COMMIT_MARGIN;
        private double activityThreshold = DEFAULT_ACTIVITY_THRESHOLD;
        private double scoreJitter = 0.0;

        private Builder() {
            weights.putAll(DEFAULT_WEIGHTS);
        }

        /** Overrides one goal's weight; must be finite and non-negative. */
        public Builder weight(GoalType type, double weight) {
            if (type == null) throw new IllegalArgumentException("type must not be null");
            if (!Double.isFinite(weight) || weight < 0.0) {
                throw new IllegalArgumentException("weight must be finite and >= 0: " + weight);
            }
            weights.put(type, weight);
            return this;
        }

        /** Sticky window; must be within {@code [0, 1]}. */
        public Builder commitMargin(double margin) {
            if (!Double.isFinite(margin) || margin < 0.0 || margin > 1.0) {
                throw new IllegalArgumentException("commitMargin must be within [0,1]: " + margin);
            }
            this.commitMargin = margin;
            return this;
        }

        /** Activity floor; must be within {@code [0, 1]}. */
        public Builder activityThreshold(double threshold) {
            if (!Double.isFinite(threshold) || threshold < 0.0 || threshold > 1.0) {
                throw new IllegalArgumentException("activityThreshold must be within [0,1]: " + threshold);
            }
            this.activityThreshold = threshold;
            return this;
        }

        /** Ranking noise; must be within {@code [0, MAX_SCORE_JITTER]}. */
        public Builder scoreJitter(double jitter) {
            if (!Double.isFinite(jitter) || jitter < 0.0 || jitter > MAX_SCORE_JITTER) {
                throw new IllegalArgumentException(
                        "scoreJitter must be within [0," + MAX_SCORE_JITTER + "]: " + jitter);
            }
            this.scoreJitter = jitter;
            return this;
        }

        public PlaystyleProfile build() {
            return new PlaystyleProfile(
                    new EnumMap<>(weights), commitMargin, activityThreshold, scoreJitter);
        }
    }

    @Override
    public String toString() {
        return "PlaystyleProfile{commitMargin=" + commitMargin
            + ", activityThreshold=" + activityThreshold
            + ", scoreJitter=" + scoreJitter
            + ", weights=" + weights + '}';
    }
}
