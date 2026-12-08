package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Which ranged weapon the executor is holding.
 *
 * <p>Only bows and crossbows are modelled. Thrown items (pearls, snowballs)
 * have their own controllers; a trident is not classified as a ranged weapon
 * yet.
 */
public enum RangedWeapon {
    /** Nothing usable in the hotbar. */
    NONE,
    /** Draws for 20 ticks, fires on release, speed scales with draw. */
    BOW,
    /** Loads for {@code getPullTime} ticks, then fires on a second use. */
    CROSSBOW
}
