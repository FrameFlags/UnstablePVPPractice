package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure W-tap state machine from the reference sword controller.
 *
 * <p>Discipline: sprint into strike range, release sprint once the next swing
 * is close to charged, swing (crit-eligible: falling and not sprinting), then
 * re-sprint immediately after the hit. The latch encodes exactly that:
 *
 * <ul>
 *   <li>set once {@code charge >= STOP_SPRINT_AT} inside strike range,</li>
 *   <li>cleared when the charge falls below {@code 0.15} after a swing,</li>
 *   <li>cleared explicitly on every executed attack.</li>
 * </ul>
 *
 * <p>Mutable by design but free of Minecraft types; state lives one instance
 * per bot inside the combat controller.
 */
public final class WTapLatch {

    private boolean suppressed;

    /**
     * Advances the latch for one tick and reports whether sprint is allowed.
     *
     * @param charge   current attack cooldown progress
     * @param distance distance to the target in blocks
     * @return {@code true} when sprint may be requested
     */
    public boolean update(float charge, double distance) {
        if (charge < MeleeRhythm.LATCH_RESET_BELOW) {
            suppressed = false;
        } else if (charge >= MeleeRhythm.STOP_SPRINT_AT && distance <= MeleeRhythm.WTAP_RANGE) {
            suppressed = true;
        }
        return !suppressed;
    }

    /** Clears the latch after an executed attack so sprint resumes with the new cycle. */
    public void onAttack() {
        suppressed = false;
    }

    /** True while sprint is deliberately released for the coming swing. */
    public boolean isSuppressed() {
        return suppressed;
    }

    /** Drops all state, e.g. on disengage or respawn. */
    public void reset() {
        suppressed = false;
    }
}
