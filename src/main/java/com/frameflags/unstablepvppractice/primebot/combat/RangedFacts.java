package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Primitive-only snapshot of the ranged engagement for one tick.
 *
 * <p>Built by {@link RangedController} from live entity state and handed to
 * the pure {@link RangedSolver}. No Minecraft types, so every row is unit
 * testable without {@code Bootstrap}.
 *
 * @param hasTarget    a hostile target resolved this tick
 * @param distance     eye-to-target-centre distance in blocks
 * @param weapon       held ranged weapon
 * @param hasAmmo      the inventory holds arrows (or a loaded crossbow)
 * @param usingRanged  the active item is this ranged weapon
 * @param useTicks     elapsed use ticks when {@code usingRanged}, else 0
 * @param pullTicks    crossbow pull time from {@code getPullTime}, else 0
 * @param charged      the held crossbow carries a loaded projectile
 * @param aimDot       current look dot the solved shot direction, in {@code [-1, 1]}
 */
public record RangedFacts(
    boolean hasTarget,
    double distance,
    RangedWeapon weapon,
    boolean hasAmmo,
    boolean usingRanged,
    int useTicks,
    int pullTicks,
    boolean charged,
    double aimDot
) {
    public RangedFacts {
        if (weapon == null) weapon = RangedWeapon.NONE;
        if (useTicks < 0) useTicks = 0;
        if (pullTicks < 0) pullTicks = 0;
        if (aimDot > 1.0) aimDot = 1.0;
        if (aimDot < -1.0) aimDot = -1.0;
    }

    /** True when at least one shot is available. */
    public boolean canShoot() {
        return hasAmmo || charged;
    }
}
