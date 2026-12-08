package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

/**
 * Execution tiers for the elytra-mace opener.
 *
 * <p>The numbers mirror the five-tier table in the PvP research
 * ({@code pvp_logic.md} section 12.1): cooldown multiplier, rechain chance,
 * aim error, overshoot height, late unequip margin and firework miss chance.
 * A perfect profile gets exactly the research timings; lower tiers fumble the
 * same mechanics instead of running a different state machine.
 *
 * <p>The tier is derived from the existing {@code aimErrorDegrees} profile
 * value, so no extra datapack key is needed and the five shipped profiles map
 * one-to-one.
 */
public enum MaceDifficulty {

    NOVICE(3.5, 0.00, 2.6, 7.0, 2.6, 0.45),
    INTERMEDIATE(2.5, 0.00, 1.8, 4.5, 1.8, 0.30),
    EXPERT(1.8, 0.25, 1.1, 2.5, 1.0, 0.15),
    MASTER(1.3, 0.60, 0.5, 1.0, 0.4, 0.05),
    PERFECT(1.0, 1.00, 0.0, 0.0, 0.0, 0.00);

    private final double cooldownMultiplier;
    private final double rechainChance;
    private final double aimErrorDegrees;
    private final double overshootHeight;
    private final double lateUnequipBlocks;
    private final double missRocketChance;

    MaceDifficulty(double cooldownMultiplier,
                   double rechainChance,
                   double aimErrorDegrees,
                   double overshootHeight,
                   double lateUnequipBlocks,
                   double missRocketChance) {
        this.cooldownMultiplier = cooldownMultiplier;
        this.rechainChance = rechainChance;
        this.aimErrorDegrees = aimErrorDegrees;
        this.overshootHeight = overshootHeight;
        this.lateUnequipBlocks = lateUnequipBlocks;
        this.missRocketChance = missRocketChance;
    }

    /** Research base cooldown, scaled by the tier's fumble factor. */
    public int cooldownTicks() {
        return (int) Math.round(MaceSolver.ELYTRA_COOLDOWN * cooldownMultiplier);
    }

    public double rechainChance() {
        return rechainChance;
    }

    public double aimErrorDegrees() {
        return aimErrorDegrees;
    }

    /** Extra climb height a sloppy pilot adds above the ten-block reserve. */
    public double overshootHeight() {
        return overshootHeight;
    }

    /** Height error below the ideal three-block release window. */
    public double lateUnequipBlocks() {
        return lateUnequipBlocks;
    }

    public double missRocketChance() {
        return missRocketChance;
    }

    public boolean isPerfect() {
        return this == PERFECT;
    }

    /**
     * Maps the existing humanization profile onto a tier. The thresholds sit
     * between the five shipped values (0, 0.4, 2, 5, 10 degrees), so a custom
     * profile falls into the nearest tier without a new config field.
     */
    public static MaceDifficulty fromHumanization(HumanizationSettings settings) {
        if (settings == null || settings.aimErrorDegrees() == 0.0) return PERFECT;
        double aim = settings.aimErrorDegrees();
        if (aim <= 0.6) return MASTER;
        if (aim <= 2.0) return EXPERT;
        if (aim <= 5.0) return INTERMEDIATE;
        return NOVICE;
    }
}
