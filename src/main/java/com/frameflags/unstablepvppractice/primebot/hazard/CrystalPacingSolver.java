package com.frameflags.unstablepvppractice.primebot.hazard;

import com.frameflags.unstablepvppractice.primebot.combat.MeleeRhythm;

/**
 * Paces crystal placement around the bot's own blasts.
 *
 * <p>Vanilla ignores a damage source no greater than the last one while the
 * target's {@code timeUntilRegen > 10}, so a crystal punched into the window
 * opened by the bot's own crystal deals nothing. The fix is not to hold the
 * next crystal (live trace: the opponent's anchor blast destroyed it during
 * the wait, 30 follow-up placements produced one punch) but to spend the
 * window on something else and place the follow-up fresh once it closes.
 *
 * <p>Only the bot's own detonation arms this delay. A melee hit also opens the
 * window, but a crystal out-damages a sword swing, so it still lands and must
 * not be suppressed.
 *
 * <p>No world state is read here; every rule is a unit-test row.
 */
public final class CrystalPacingSolver {

    /** Vanilla crosses {@code timeUntilRegen > 10} ten ticks after a hit. */
    public static final int PLACEMENT_DELAY_TICKS = MeleeRhythm.REGEN_WINDOW_TICKS;

    private CrystalPacingSolver() {
    }

    /**
     * @param ticksSinceOwnDetonation ticks since the bot's last crystal blast,
     *                                {@link #PLACEMENT_DELAY_TICKS} or more
     *                                when no blast is pending
     */
    public static boolean allowsPlacement(int ticksSinceOwnDetonation) {
        return ticksSinceOwnDetonation >= PLACEMENT_DELAY_TICKS;
    }
}
