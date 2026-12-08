package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Cross-tick clutch bookkeeping: a bucket is spent once per fall, and the
 * pickup window opens after landing.
 */
public final class ClutchLatch {

    private boolean placed;
    private int ticksSincePlace;

    void onPlace() {
        placed = true;
        ticksSincePlace = 0;
    }

    void tick() {
        ticksSincePlace++;
    }

    boolean placed() {
        return placed;
    }

    int ticksSincePlace() {
        return ticksSincePlace;
    }

    /** True when the pickup window has expired. */
    boolean pickupExpired() {
        return ticksSincePlace > DefenseRhythm.CLUTCH_PICKUP_MAX_TICKS;
    }

    public boolean isPlaced() {
        return placed;
    }

    /** Drops all state; call on death, respawn and disengage. */
    public void reset() {
        placed = false;
        ticksSincePlace = 0;
    }
}
