package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * Stable identity of every tactical goal the decision engine can select.
 *
 * <p>{@link #IDLE} is the fallback: the engine reports it when every scorable
 * goal falls below the profile's activity threshold. It is never scored by a
 * {@link TacticalGoal}; it exists so snapshots, plans and diagnostics have one
 * closed vocabulary.
 */
public enum GoalType {

    /** Escape lethal danger: fire/lava, long falls, incoming critical threats. */
    EMERGENCY_SURVIVAL,

    /** Recover vitals: eat, drink, prep before re-engaging. */
    SUSTAIN,

    /** Close distance and trade in melee range. */
    MELEE_ENGAGE,

    /** Chase a target that is outside melee reach but still worth engaging. */
    PURSUIT,

    /** Target is blocking: approach and break the guard with an axe. */
    SHIELD_BREAK,

    /** Maintain mid-range fire with a bow/crossbow. */
    RANGED_SUPPRESSION,

    /** Set up a mace dive or smash: needs altitude and a lift method. */
    MACE_DIVE,

    /** Place and detonate crystals/anchors at close range. */
    EXPLOSIVE_ASSAULT,

    /** No enemies in range and loot is on the ground: collect it. */
    LOOT_ECONOMY,

    /** Nothing worth doing: hold position. */
    IDLE
}
