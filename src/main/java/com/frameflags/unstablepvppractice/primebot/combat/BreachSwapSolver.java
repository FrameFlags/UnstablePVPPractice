package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Decides when a charged sword swing should carry a Breach mace's enchantment.
 *
 * <p>Vanilla computes an attack's damage and cooldown one tick before its
 * enchantments, so selecting the Breach mace in the same tick as a fully
 * charged sword swing makes that swing ignore armour points. It only pays
 * against an armoured target and only while the charge came from the sword;
 * a half-charged swap spends a long mace cooldown for no gain. Shield-break
 * windows and blocking targets use the ordinary swing.
 *
 * <p>Pure math: every rule is a unit-test row.
 */
public final class BreachSwapSolver {

    /** Below this armour value the ignored points are not worth the swap. */
    public static final double MIN_TARGET_ARMOR = 4.0;
    /** Charge at or above this is the sword's full-damage swing. */
    public static final float MIN_CHARGE = 0.95f;

    private BreachSwapSolver() {
    }

    public static boolean swap(double targetArmor, int breachSlot, float charge,
                               boolean guardWindow, boolean targetBlocking) {
        return breachSlot >= 0 && breachSlot <= 8
            && targetArmor >= MIN_TARGET_ARMOR
            && charge >= MIN_CHARGE
            && !guardWindow
            && !targetBlocking;
    }
}
