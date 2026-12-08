package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * What may spend the target's current damage window.
 *
 * @param winner        the instance allowed to land this tick, {@code NONE} to hold
 * @param expectedDamage that instance's predicted damage, {@code 0} when holding
 * @param ticksUntilOpen ticks until the window reopens; {@code 0} when it is open
 */
public record DamageWindowPlan(
    Instance winner,
    double expectedDamage,
    int ticksUntilOpen
) {

    /** The damage instances PrimeBot can spend a window on. */
    public enum Instance {
        NONE,
        CRYSTAL,
        MACE,
        AXE,
        SWORD,
        SPEAR
    }

    public DamageWindowPlan {
        winner = winner == null ? Instance.NONE : winner;
        if (ticksUntilOpen < 0) ticksUntilOpen = 0;
    }

    private static final DamageWindowPlan HOLD = new DamageWindowPlan(Instance.NONE, 0.0, 0);

    /** The window is closed: nothing lands, and the caller must not spend. */
    public static DamageWindowPlan hold(int ticksUntilOpen) {
        return new DamageWindowPlan(Instance.NONE, 0.0, Math.max(1, ticksUntilOpen));
    }

    /** Nothing is ready even though the window is open. */
    public static DamageWindowPlan idle() {
        return HOLD;
    }

    public static DamageWindowPlan spend(Instance winner, double damage) {
        return new DamageWindowPlan(winner, damage, 0);
    }

    /** True when the given instance is the one this plan allows. */
    public boolean allows(Instance instance) {
        return winner != Instance.NONE && winner == instance;
    }

    public boolean isHolding() {
        return winner == Instance.NONE;
    }
}
