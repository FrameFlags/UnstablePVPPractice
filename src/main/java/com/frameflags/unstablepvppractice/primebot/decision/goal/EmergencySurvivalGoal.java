package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Escape lethal physical danger.
 *
 * <p>Three independent risks feed this goal; the highest wins:
 * <ul>
 *   <li>long falls — only mitigable with a clutch block/water, so the score
 *       is discounted hard without one</li>
 *   <li>lava contact — always urgent</li>
 *   <li>ordinary burning — scaled by missing health, and silent in water:
 *       a Fire Aspect tick on a nearly full bot must not outbid the fight,
 *       while the same tick at 30% health has to</li>
 *   <li>critical threat severity — mitigated by having a pearl</li>
 * </ul>
 *
 * <p>Scores are absolute, not relative to health: a bot at 3 HP being chased
 * still prefers eating (SUSTAIN) over a panic pearl, because sustain's curve
 * is steeper inside the same range. Emergency overtakes once a fall, lava, or
 * a severity above ~0.8 lands. Threat severity alone is discounted for an
 * armed bot above {@link #TRADE_ZERO_HP} HP: trading is the human answer
 * at full health, not spending five hearts on an escape pearl.
 *
 * <p>The finish window is the one exception: with the target at or below
 * {@link SustainGoal#FINISH_TARGET_HEALTH} and the bot above
 * {@link SustainGoal#FINISH_SAFETY_FLOOR}, threat severity alone must not
 * force an escape. Pearl-dodging a crystal at 7 HP while the opponent sits at
 * 6 HP loses the trade every other goal is set up to win; only physical
 * danger — a fall in progress, lava, fire — still outranks the kill.
 */
public final class EmergencySurvivalGoal implements TacticalGoal {

    /** Fall distance where risk starts to matter. */
    public static final double FALL_RAMP_START = 3.0;
    /** Fall distance treated as lethal without intervention. */
    public static final double FALL_RAMP_END = 10.0;
    /** Risk score while standing in lava, and the cap for ordinary fire. */
    public static final double FIRE_RISK = 0.95;
    /**
     * Missing-health fraction at which ordinary fire reaches {@link #FIRE_RISK}.
     * Thirty percent health left is where a burn tick starts to be the thing
     * that kills, so the curve is full there and zero at full health.
     */
    public static final double FIRE_HEALTH_RAMP = 0.70;
    /** Threat severity floor for urgent escape. */
    public static final double THREAT_RAMP_START = 0.55;
    /** Threat severity at which escape is maximally urgent. */
    public static final double THREAT_RAMP_END = 0.95;
    /** Multiplier on fall risk when no clutch item is available. */
    public static final double NO_CLUTCH_FACTOR = 0.40;
    /** Multiplier on threat risk when no pearl is available. */
    public static final double NO_TELEPORT_FACTOR = 0.55;

    /**
     * Health where a close hostile stops being an emergency for an armed bot.
     * Healthy players trade; the mace recordings showed full-health bots
     * spending a pearl and five hearts at point blank instead of blocking and
     * swinging. Absolute HP, not a fraction, keeps this stable in fixtures that
     * scale max health. Physical danger is not discounted by this band.
     */
    public static final double TRADE_FULL_HP = 7.0;
    /** Health above which threat severity alone never forces an escape. */
    public static final double TRADE_ZERO_HP = 13.0;

    @Override
    public GoalType type() {
        return GoalType.EMERGENCY_SURVIVAL;
    }

    @Override
    public double evaluate(GoalContext context) {
        GoalContext.SelfFacts self = context.self();
        GoalContext.KitFacts kit = context.kit();
        GoalContext.ThreatFacts threat = context.threat();

        double fallRisk = UtilityCurve.ramp(self.fallDistance(), FALL_RAMP_START, FALL_RAMP_END)
            * (kit.hasClutch() ? 1.0 : NO_CLUTCH_FACTOR);
        double fireRisk = fireRisk(self);
        if (finishWindow(context)) {
            return UtilityCurve.clamp01(Math.max(fallRisk, fireRisk));
        }
        double severity = Math.max(threat.highestSeverity(), threat.projectileSeverity());
        double trade = kit.hasMeleeWeapon()
            ? UtilityCurve.inverseRamp(self.health(), TRADE_FULL_HP, TRADE_ZERO_HP)
            : 1.0;
        double threatRisk = UtilityCurve.ramp(severity, THREAT_RAMP_START, THREAT_RAMP_END)
            * (kit.hasTeleport() ? 1.0 : NO_TELEPORT_FACTOR) * trade;

        return UtilityCurve.clamp01(Math.max(Math.max(fallRisk, fireRisk), threatRisk));
    }

    /**
     * Target nearly dead and the bot healthy enough to press it. The bounds
     * are shared with {@link SustainGoal} so both goals flip on the same tick.
     */
    private static boolean finishWindow(GoalContext context) {
        GoalContext.TargetFacts target = context.target();
        return target != null
            && target.health() <= SustainGoal.FINISH_TARGET_HEALTH
            && context.selfHealthFraction() >= SustainGoal.FINISH_SAFETY_FLOOR;
    }

    /**
     * Lava ignores health because the damage per tick is fixed and lethal.
     * Ordinary fire is a slow drain, so it only outranks the fight once the
     * bot is actually low; water extinguishes it and needs no reaction.
     */
    private static double fireRisk(GoalContext.SelfFacts self) {
        if (self.inLava()) return FIRE_RISK;
        if (!self.onFire() || self.inWater()) return 0.0;
        return FIRE_RISK * UtilityCurve.ramp(1.0 - self.healthFraction(), 0.0, FIRE_HEALTH_RAMP);
    }
}
