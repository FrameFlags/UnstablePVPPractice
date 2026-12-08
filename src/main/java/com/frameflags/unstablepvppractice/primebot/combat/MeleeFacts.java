package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Immutable, primitive-only snapshot of everything the melee rhythm decision
 * needs for one tick.
 *
 * <p>Pure data: no Minecraft handles, no item stacks. The MC bridge
 * ({@code MeleeController}) fills this from the live player entity and the
 * perception snapshot; unit tests build it by hand.
 *
 * @param targetValid       a live, hostile target exists
 * @param distance          eye-to-body-centre span, the same one vanilla measures before its reach check
 * @param facingDot         dot product of the look direction and the direction to the target
 * @param charge            current attack cooldown progress, {@code [0, 1]}
 * @param onGround          whether the bot stands on ground
 * @param falling           vanilla's crit precondition: airborne with accumulated fall distance
 * @param targetVulnerable  the target is outside its damage-immunity window, so a swing lands
 * @param hasWeapon         a melee-capable item is held in the main hand
 * @param friendlyInCone    a non-hostile player sits inside the swing cone
 * @param jumpCooldownTicks remaining ticks before another jump-reset is allowed
 * @param targetVisible     the target is in line of sight; melee reaches through
 *                          walls in vanilla, but a human does not swing at a
 *                          body it cannot see
 */
public record MeleeFacts(
    boolean targetValid,
    double distance,
    double facingDot,
    float charge,
    boolean onGround,
    boolean falling,
    boolean targetVulnerable,
    boolean hasWeapon,
    boolean friendlyInCone,
    int jumpCooldownTicks,
    double targetArmor,
    int breachSlot,
    boolean targetVisible
) {
    public MeleeFacts {
        charge = Math.clamp(charge, 0.0f, 1.0f);
        if (jumpCooldownTicks < 0) jumpCooldownTicks = 0;
        targetArmor = Math.max(0.0, targetArmor);
    }

    /** Fixtures written before Breach swapping keep their original shape. */
    public MeleeFacts(boolean targetValid, double distance, double facingDot, float charge,
                      boolean onGround, boolean falling, boolean targetVulnerable,
                      boolean hasWeapon, boolean friendlyInCone, int jumpCooldownTicks) {
        this(targetValid, distance, facingDot, charge, onGround, falling, targetVulnerable,
                hasWeapon, friendlyInCone, jumpCooldownTicks, 0.0, -1, true);
    }

    /** True when the target is inside the vanilla-mirrored swing range. */
    public boolean inAttackRange() {
        return distance <= MeleeRhythm.ATTACK_RANGE;
    }

    /** True when the bot is aimed at the target closely enough to swing. */
    public boolean aimed() {
        return facingDot >= MeleeRhythm.FACING_DOT;
    }
}
