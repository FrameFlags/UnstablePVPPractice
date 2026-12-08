package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Recover vitals: eat when hurt or hungry.
 *
 * <p>The need term is the max of two curves — health deficit and hunger
 * deficit — because either alone justifies a break. Only the hunger curve is
 * discounted by enemy distance: a hungry bot can wait for space, while a hurt
 * bot cannot. Vanilla damage does not cancel an item use, and a golden apple
 * stays edible at full hunger, so a bite started in melee finishes; gating the
 * health curve on distance only kept the bot trading at 5 HP with the apple in
 * its hand. The consume solver, not this score, decides when a bite may start.
 *
 * <p>A target inside {@link #FINISH_TARGET_HEALTH} is a different trade: the
 * bot should close the kill instead of topping up, or the health need pins
 * SUSTAIN above melee for the whole low-health exchange. The mirror showed
 * exactly that - SUSTAIN plus EMERGENCY held 93% of ticks while the target sat
 * at 1-4 HP. The discount is gated on {@link #FINISH_SAFETY_FLOOR} so a
 * genuinely hurt bot still eats first.
 */
public final class SustainGoal implements TacticalGoal {

    /** Missing-health fraction where healing starts to matter. */
    public static final double HEALTH_NEED_START = 0.20;
    /** Missing-health fraction where health need saturates. */
    public static final double HEALTH_NEED_FULL = 0.55;
    /** Missing-health fraction where the critical push begins. */
    public static final double CRITICAL_PUSH_START = 0.55;
    /** Missing-health fraction where the critical push saturates. */
    public static final double CRITICAL_PUSH_FULL = 0.85;
    /** Hunger level where the bot starts caring about food. */
    public static final double HUNGER_START = 14.0;
    /** Hunger level treated as starving. */
    public static final double HUNGER_FULL = 6.0;
    /** Hunger-only need contributes at this fraction of health need. */
    public static final double HUNGER_WEIGHT = 0.80;
    /** Fallback factor when only buff potions remain (no real healing). */
    public static final double NO_HEAL_FACTOR = 0.30;
    /** Enemy distance where eating is completely unsafe. */
    public static final double SAFETY_START = 2.0;
    /** Enemy distance where eating is fully safe. */
    public static final double SAFETY_FULL = 8.0;
    /** Target health at or below which the finish window opens. */
    public static final float FINISH_TARGET_HEALTH = 8.0f;
    /** Own health fraction that must hold before pressing a finish. */
    public static final double FINISH_SAFETY_FLOOR = 0.35;
    /** Multiplier on the need score inside the finish window. */
    public static final double FINISH_DISCOUNT = 0.60;

    @Override
    public GoalType type() {
        return GoalType.SUSTAIN;
    }

    @Override
    public double evaluate(GoalContext context) {
        GoalContext.KitFacts kit = context.kit();
        double itemFactor = kit.hasHealItem()
            ? 1.0
            : (kit.hasBuffItem() ? NO_HEAL_FACTOR : 0.0);
        if (itemFactor <= 0.0) return 0.0;

        double missing = 1.0 - context.selfHealthFraction();
        double healthNeed = Math.max(
            UtilityCurve.ramp(missing, HEALTH_NEED_START, HEALTH_NEED_FULL),
            UtilityCurve.ramp(missing, CRITICAL_PUSH_START, CRITICAL_PUSH_FULL));
        double hungerNeed = UtilityCurve.ramp(
            HUNGER_START - context.self().foodLevel(), 0.0, HUNGER_START - HUNGER_FULL)
            * HUNGER_WEIGHT;

        double safety = 1.0;
        if (context.hasTarget()) {
            safety = UtilityCurve.ramp(
                context.target().distance(), SAFETY_START, SAFETY_FULL);
        }

        // Health is distance-independent; only a hunger-driven bite waits for
        // space, because that one can.
        double need = Math.max(healthNeed, hungerNeed * safety);

        // Finish window: a nearly-dead target is worth more than the heal.
        // Gated on the safety floor so this never overrides a real self-heal.
        if (context.hasTarget()
                && context.target().health() <= FINISH_TARGET_HEALTH
                && context.selfHealthFraction() >= FINISH_SAFETY_FLOOR) {
            need *= FINISH_DISCOUNT;
        }

        return UtilityCurve.clamp01(need * itemFactor);
    }
}
