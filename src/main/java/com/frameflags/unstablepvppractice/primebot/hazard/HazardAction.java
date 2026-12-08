package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * The concrete world write the hazard controller performs this tick.
 *
 * <p>Placement and detonation are separate ticks on purpose: the crystal is
 * an entity that has to exist before it can be attacked, and a respawn
 * anchor has to be charged before the overworld interaction detonates it.
 */
public enum HazardAction {

    /** Place obsidian at the candidate base, then re-scan next tick. */
    PLACE_OBSIDIAN,

    /** Place an End Crystal on an obsidian base. */
    PLACE_CRYSTAL,

    /** Attack the crystal we placed and recorded. */
    DETONATE_CRYSTAL,

    /** Place a Respawn Anchor on a solid base. */
    PLACE_ANCHOR,

    /** Add one glowstone charge to a placed anchor. */
    CHARGE_ANCHOR,

    /** Use a charged anchor in the Overworld. */
    DETONATE_ANCHOR,

    /** Place a cobweb in the target's feet cell. */
    PLACE_WEB,

    /** Empty a lava bucket into the target's feet cell. */
    PLACE_LAVA,

    /** No safe or useful hazard play this tick. */
    NONE
}
