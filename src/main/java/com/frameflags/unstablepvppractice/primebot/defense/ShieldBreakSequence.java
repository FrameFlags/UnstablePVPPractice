package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Counter-turtle state machine: axe out, wait out the guard, sword back.
 *
 * <p>Pure: the bridge reports the live selected slot, the slots that hold the
 * axe and sword, and whether the target is still blocking; the sequence
 * answers with the slot it wants selected (or {@code -1} for no change).
 * Selection is applied as a queued actuation action, so the feedback arrives
 * one tick later — the phase machine is built around that latency.
 *
 * <p>The guard window is a commitment, not a condition: the charge that the
 * axe swing needs is reset by the hand change, so once the axe is out the
 * window has to survive both the target dropping its guard and the decision
 * flipping away from shield-break. Otherwise the bot swaps back before the
 * swing can land and the counter-turtle exchange livelocks.
 */
public final class ShieldBreakSequence {

    /** Sequence phases, in order of occurrence. */
    public enum Phase {
        IDLE,
        SWAP_TO_AXE,
        GUARD_WINDOW,
        SWAP_BACK
    }

    /**
     * One step's outcome.
     *
     * @param phase             current phase after this update
     * @param selectSlot  slot to select, or {@code -1} for no change
     */
    public record Step(Phase phase, int selectSlot) {

        public static final Step IDLE = new Step(Phase.IDLE, -1);

        public boolean selects() {
            return selectSlot >= 0;
        }
    }

    private Phase phase = Phase.IDLE;
    private int phaseTicks;
    private int reentryCooldownTicks;

    /**
     * Advances the sequence one tick.
     *
     * @param intent         the decision engine's winner is shield-break
     * @param targetValid    a live hostile target exists
     * @param targetBlocking the target currently holds an active block
     * @param selectedSlot   live selected hotbar slot of the bot
     * @param axeSlot        inventory slot holding a shield-breaking melee weapon, {@code -1} when absent
     * @param swordSlot      follow-through slot: the preferred weapon after the axe drops the shield (a mace for the stun slam, or the best sword/hitter otherwise), {@code -1} when absent
     * @return the step for this tick
     */
    public Step update(boolean intent,
                       boolean targetValid,
                       boolean targetBlocking,
                       int selectedSlot,
                       int axeSlot,
                       int swordSlot) {
        switch (phase) {
            case IDLE -> {
                boolean wanted = intent && targetValid && targetBlocking && axeSlot >= 0;
                if (!wanted || reentryCooldownTicks > 0) {
                    if (reentryCooldownTicks > 0) {
                        reentryCooldownTicks--;
                    }
                    return Step.IDLE;
                }
                phase = Phase.SWAP_TO_AXE;
                phaseTicks = 0;
                return selectedSlot == axeSlot
                        ? enterGuardWindow()
                        : new Step(Phase.SWAP_TO_AXE, axeSlot);
            }
            case SWAP_TO_AXE -> {
                phaseTicks++;
                if (!intent || !targetValid || phaseTicks > DefenseRhythm.SWAP_TIMEOUT_TICKS) {
                    return toSwapBack();
                }
                if (selectedSlot == axeSlot) {
                    return enterGuardWindow();
                }
                return new Step(Phase.SWAP_TO_AXE, axeSlot);
            }
            case GUARD_WINDOW -> {
                phaseTicks++;
                // Once the axe is out the swing is owed. A dropped guard is the hit
                // this swap exists for, and the decision flips away from SHIELD_BREAK
                // the moment the guard drops; aborting on either would swap the sword
                // back, reset the attack charge on the hand change and guarantee the
                // axe never lands. Only a dead target or the window cap ends it.
                if (!targetValid || phaseTicks > DefenseRhythm.GUARD_WINDOW_MAX_TICKS) {
                    return toSwapBack();
                }
                return new Step(Phase.GUARD_WINDOW, -1);
            }
            case SWAP_BACK -> {
                phaseTicks++;
                boolean wantsSword = swordSlot >= 0 && selectedSlot != swordSlot
                        && phaseTicks <= DefenseRhythm.SWAP_TIMEOUT_TICKS;
                if (wantsSword) {
                    return new Step(Phase.SWAP_BACK, swordSlot);
                }
                phase = Phase.IDLE;
                phaseTicks = 0;
                reentryCooldownTicks = DefenseRhythm.BREAK_REENTRY_COOLDOWN_TICKS;
                return Step.IDLE;
            }
            default -> {
                return Step.IDLE;
            }
        }
    }

    private Step enterGuardWindow() {
        phase = Phase.GUARD_WINDOW;
        phaseTicks = 0;
        return new Step(Phase.GUARD_WINDOW, -1);
    }

    private Step toSwapBack() {
        phase = Phase.SWAP_BACK;
        phaseTicks = 0;
        return new Step(Phase.SWAP_BACK, -1);
    }

    public Phase getPhase() {
        return phase;
    }

    /** Ticks spent in the current phase. */
    public int getPhaseTicks() {
        return phaseTicks;
    }

    /**
     * True while the axe is out and the guard window has lasted long enough
     * for the melee pass to take its shield-breaking swing.
     */
    public boolean guardWindowOpen() {
        return phase == Phase.GUARD_WINDOW && phaseTicks >= DefenseRhythm.GUARD_WINDUP_TICKS;
    }

    /** Drops all state; call on death, respawn and disengage. */
    public void reset() {
        phase = Phase.IDLE;
        phaseTicks = 0;
        reentryCooldownTicks = 0;
    }
}
