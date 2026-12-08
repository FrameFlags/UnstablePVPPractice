package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * What the bot wants to be doing right now, in execution-neutral terms.
 *
 * <p>Intents are the contract between the decision engine (Phase 5) and the
 * execution controllers that will land in later phases (melee, defense,
 * advanced techniques). A plan names the intent and the range it wants; it
 * never contains movement math, timing windows or click scheduling.
 */
public enum ActionIntent {

    /** Hold position, do nothing. */
    IDLE,

    /** Escape critical physical danger using a terraform clutch (water bucket, blocks). */
    CLUTCH,

    /** Escape using pearl teleportation. */
    ESCAPE_TELEPORT,

    /** Eat or drink. */
    CONSUME,

    /** Close to melee range and attack. */
    MELEE_APPROACH,

    /** Close and break the target's shield guard with an axe. */
    SHIELD_BREAK,

    /** Hold mid range and fire a bow/crossbow. */
    RANGED_POSITION,

    /** Gain altitude and line up a smash/dive. */
    MACE_SETUP,

    /** Place and detonate an explosive assault (crystal, anchor). */
    EXPLOSIVE_SETUP,

    /** Walk to dropped items and pick them up. */
    LOOT
}
