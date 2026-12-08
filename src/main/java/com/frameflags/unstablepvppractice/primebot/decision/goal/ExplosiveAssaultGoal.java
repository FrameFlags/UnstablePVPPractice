package com.frameflags.unstablepvppractice.primebot.decision.goal;

import com.frameflags.unstablepvppractice.primebot.decision.GoalContext;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.decision.TacticalGoal;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * Place and detonate an explosive assault (end crystal, respawn anchor).
 *
 * <p>Close-range tool: full utility inside 4 blocks, gone past 7. That is the
 * real placement window — obsidian under the target's feet needs survival
 * reach, and the blast still has to catch them. The self gate matters - a bot
 * below 35% health should not stand in its own blast radius, so utility is cut
 * to a quarter. The one exception is an offhand totem against a target at or
 * below {@link #TRADE_TARGET_HEALTH}: the blast kills us and the target in the
 * same tick, so the totem buys the kill. The hazard solver applies a second,
 * hard predicted-damage budget before it ever places anything, so the goal's
 * optimism cannot turn into suicide.
 *
 * <p>Crystals and anchors are the reason this goal outranks the sword in a
 * crystal kit; area-denial items (cobweb, lava) share the intent but not the
 * priority, because a lava bucket at sword range is a self-burn, not a combo.
 * The hazard controller decides which of the two plays is safe.
 */
public final class ExplosiveAssaultGoal implements TacticalGoal {

    /** Full utility at or inside this distance. */
    public static final double RANGE_FULL = 4.0;
    /** Utility reaches zero at this distance. */
    public static final double RANGE_ZERO = 7.0;
    /** Own health fraction below which self-damage is unacceptable. */
    public static final double LOW_HP_FRACTION = 0.35;
    /** Multiplier while own health is low. */
    public static final double LOW_HP_FACTOR = 0.25;
    /** Multiplier for an unseen target. */
    public static final double UNSEEN_FACTOR = 0.20;
    /** Preference for a real blast (crystal or anchor). */
    public static final double EXPLOSIVE_PREFERENCE = 1.0;
    /** Preference when only cobweb or lava is available. */
    public static final double AREA_DENIAL_PREFERENCE = 0.55;
    /**
     * Target health at or below which an offhand totem licenses the trade.
     *
     * <p>The hazard solver already refuses a blast that cannot take
     * {@link com.frameflags.unstablepvppractice.primebot.hazard.HazardSolver#MIN_TARGET_DAMAGE} off the
     * target, and that floor is one gapple's worth of health. Finishing a
     * target this hurt is worth a totem; a healthy target is not.
     */
    public static final float TRADE_TARGET_HEALTH = 8.0f;

    @Override
    public GoalType type() {
        return GoalType.EXPLOSIVE_ASSAULT;
    }

    @Override
    public double evaluate(GoalContext context) {
        if (!context.hasTarget()) return 0.0;
        if (!context.kit().hasExplosive() && !context.kit().hasAreaDenial()) return 0.0;
        GoalContext.TargetFacts target = context.target();

        double proximity = UtilityCurve.inverseRamp(target.distance(), RANGE_FULL, RANGE_ZERO);
        // The low-health cut keeps the bot out of its own blast, but a totem
        // in the offhand turns that blast into a resurrection. When the target
        // is also finishable, trading the totem for the kill is the play.
        boolean totemTrade = context.kit().hasDeathProtection()
            && target.health() <= TRADE_TARGET_HEALTH;
        double selfPreservation = context.selfHealthFraction() >= LOW_HP_FRACTION || totemTrade
            ? 1.0
            : LOW_HP_FACTOR;
        double awareness = target.visible() ? 1.0 : UNSEEN_FACTOR;
        double preference = context.kit().hasExplosive()
            ? EXPLOSIVE_PREFERENCE
            : AREA_DENIAL_PREFERENCE;

        return UtilityCurve.clamp01(proximity * selfPreservation * awareness * preference);
    }
}
