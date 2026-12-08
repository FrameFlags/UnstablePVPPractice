package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Inputs to {@link DamageWindowSolver}: the target's immunity counter plus one
 * readiness/damage pair per damage instance the bot could spend.
 *
 * <p>Every field is a primitive on purpose. Readiness is the caller's verdict
 * (reach, charge, cooldown, ammo) so the solver never re-derives a gate that a
 * controller already owns; it only decides who may spend the window.
 */
public record DamageWindowFacts(
    int targetRegenTicks,
    boolean crystalReady,
    double crystalDamage,
    boolean maceReady,
    double maceDamage,
    boolean axeReady,
    double axeDamage,
    boolean swordReady,
    double swordDamage,
    boolean spearReady,
    double spearDamage
) {

    /** No instance available this tick: rank nothing, spend nothing. */
    public static DamageWindowFacts idle(int targetRegenTicks) {
        return new DamageWindowFacts(targetRegenTicks,
            false, 0.0, false, 0.0, false, 0.0, false, 0.0, false, 0.0);
    }

    public DamageWindowFacts withCrystal(boolean ready, double damage) {
        return new DamageWindowFacts(targetRegenTicks, ready, damage, maceReady, maceDamage,
            axeReady, axeDamage, swordReady, swordDamage, spearReady, spearDamage);
    }

    public DamageWindowFacts withSword(boolean ready, double damage) {
        return new DamageWindowFacts(targetRegenTicks, crystalReady, crystalDamage, maceReady,
            maceDamage, axeReady, axeDamage, ready, damage, spearReady, spearDamage);
    }

    /** Damage each instance would deal if it spent the window. */
    public double damageOf(DamageWindowPlan.Instance instance) {
        return switch (instance) {
            case NONE -> 0.0;
            case CRYSTAL -> crystalDamage;
            case MACE -> maceDamage;
            case AXE -> axeDamage;
            case SWORD -> swordDamage;
            case SPEAR -> spearDamage;
        };
    }

    /** Whether the instance could fire this tick, ignoring the window. */
    public boolean readyOf(DamageWindowPlan.Instance instance) {
        return switch (instance) {
            case NONE -> false;
            case CRYSTAL -> crystalReady;
            case MACE -> maceReady;
            case AXE -> axeReady;
            case SWORD -> swordReady;
            case SPEAR -> spearReady;
        };
    }
}
