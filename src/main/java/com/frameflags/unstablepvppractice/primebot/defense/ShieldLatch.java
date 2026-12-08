package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Cross-tick shield bookkeeping: how long the guard has been up, when it may
 * come up again, and how long it must stay up after absorbing a hit.
 *
 * <p>Pure state, mutated only by {@link ShieldSolver}. The engine remains the
 * source of truth for whether a block is actually active; this class tracks
 * the intent side (streaks, cooldowns, holds).
 */
public final class ShieldLatch {

    private boolean raised;
    private int raisedTicks;
    private int threatStreak;
    private int reblockCooldownTicks;
    private int minHoldTicks;
    private int diveHoldTicks;

    /** Called while the engine reports an active block. */
    void onBlockingTick(boolean enemySwung) {
        raisedTicks++;
        if (enemySwung) {
            minHoldTicks = DefenseRhythm.BLOCKHIT_MIN_HOLD_TICKS;
        }
        if (minHoldTicks > 0) {
            minHoldTicks--;
        }
    }

    /** Called while the engine reports no active block. */
    void onNotBlockingTick() {
        if (reblockCooldownTicks > 0) {
            reblockCooldownTicks--;
        }
    }

    void onRaise() {
        raised = true;
        raisedTicks = 0;
        threatStreak = 0;
    }

    void onLower() {
        raised = false;
        raisedTicks = 0;
        minHoldTicks = 0;
        reblockCooldownTicks = DefenseRhythm.REBLOCK_COOLDOWN_TICKS;
    }

    void onThreatTick() {
        threatStreak++;
    }

    void clearThreatStreak() {
        threatStreak = 0;
    }

    /** Ages the post-dive hold; called once per solve pass. */
    void tickDiveHold() {
        if (diveHoldTicks > 0) {
            diveHoldTicks--;
        }
    }

    void onDiveDetected() {
        diveHoldTicks = DefenseRhythm.MACE_DIVE_HOLD_TICKS;
    }

    /**
     * True while the guard is still covering a dive that is no longer visible
     * as one, e.g. because the attacker swapped to the follow-up weapon.
     */
    boolean diveHeld() {
        return diveHoldTicks > 0;
    }

    boolean sustains() {
        return threatStreak >= DefenseRhythm.SUSTAIN_TICKS;
    }

    boolean reblockReady() {
        return reblockCooldownTicks <= 0;
    }

    int getRaisedTicks() {
        return raisedTicks;
    }

    int getMinHoldTicks() {
        return minHoldTicks;
    }

    public int getReblockCooldownTicks() {
        return reblockCooldownTicks;
    }

    public int getThreatStreak() {
        return threatStreak;
    }

    public boolean isRaised() {
        return raised;
    }

    /** Drops all state; call on death, respawn and disconnect. */
    public void reset() {
        raised = false;
        raisedTicks = 0;
        threatStreak = 0;
        reblockCooldownTicks = 0;
        minHoldTicks = 0;
        diveHoldTicks = 0;
    }
}
