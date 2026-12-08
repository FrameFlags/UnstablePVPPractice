package com.frameflags.unstablepvppractice.primebot.capability;

/**
 * Stable taxonomy of generic item capabilities.
 *
 * <p>Classification is component/tag evidence only. No item-name matching,
 * no {@code ItemStack.toString()}, no legacy NBT inspection.
 */
public enum ItemCapability {
    /** Direct melee damage (swords, axes, and component-backed equivalents). */
    MELEE_STRIKE,
    /** Disables or breaks raised shields (axes and equivalents). */
    SHIELD_BREAK,
    /** Falling smash bonus (maces and equivalents). */
    SMASH_ATTACK,
    /** Fires or throws a projectile (bows, crossbows, thrown items). */
    RANGED_PROJECTILE,
    /** Supplies a ranged weapon with ammunition (arrows, loaded crossbows). */
    RANGED_AMMO,
    /** Blocks incoming damage while raised (shields and equivalents). */
    DEFENSE_BLOCK,
    /** Restores health or hunger when consumed. */
    CONSUME_HEAL,
    /** Grants a status effect when consumed. */
    CONSUME_BUFF,
    /** Self-propulsion (wind charges and equivalents). */
    MOBILITY_PROPEL,
    /** Deployable wing lift (elytra and component-backed equivalents). */
    GLIDE,
    /** Sustained aerial thrust while gliding (firework rockets and equivalents). */
    AERIAL_BOOST,
    /** Long-range repositioning (ender pearls and equivalents). */
    MOBILITY_TELEPORT,
    /** Fall survival (water buckets and equivalents). */
    TERRAIN_CLUTCH,
    /** Denies or controls terrain (cobwebs, lava, and equivalents). */
    AREA_DENIAL,
    /** Explosive placement or detonation hazard (crystals, anchors, TNT). */
    EXPLOSIVE_HAZARD,
    /** Prevents one lethal hit when carried (totems and equivalents). */
    DEATH_PROTECTION
}
