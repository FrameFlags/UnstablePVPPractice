package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Footwork constants for the melee exchange.
 *
 * <p>The orbit and combo-break inputs are the reference sword controllers'
 * strafe behaviour (see {@code D:\research_bots\pvp_logic.md} §4.4 spacing and
 * §4.6 combo escape) expressed as vanilla movement inputs. The probe distance
 * matches the bot's 0.6-wide bounding box plus one step, so a wall is seen
 * before the body can touch it.
 */
public final class MeleeFootwork {

    private MeleeFootwork() {}

    /** Inside this band the bot orbits instead of walking the approach line. */
    public static final double ORBIT_MIN = MeleeRhythm.APPROACH_DISTANCE;

    /** Outside this band the bot closes the gap; see {@link MeleeRhythm#LEASH_DISTANCE}. */
    public static final double ORBIT_MAX = MeleeRhythm.LEASH_DISTANCE;

    /** A hurt marker inside this range means the opponent is on top of the bot. */
    public static final double COMBO_BREAK_RANGE = 3.0;

    /** Backward input while a combo lands. */
    public static final float RETREAT_INPUT = 0.6f;

    /** Sideways input while a combo lands; wide enough to leave the swing line. */
    public static final float COMBO_STRAFE = 0.8f;

    /** Sideways input while orbiting. */
    public static final float CIRCLE_INPUT = 0.5f;

    /** Ticks per orbit direction before the bot reverses. */
    public static final int STRAFE_PERIOD = 20;

    /** Wall and ceiling probe distance from the feet. */
    public static final double PROBE_DISTANCE = 0.7;
}
