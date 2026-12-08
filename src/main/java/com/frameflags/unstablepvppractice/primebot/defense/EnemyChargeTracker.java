package com.frameflags.unstablepvppractice.primebot.defense;

import java.util.ArrayDeque;

/**
 * Per-target attack-charge history: turns a stream of observed enemy charges
 * into a slope, a short-horizon prediction, and a swing flag.
 *
 * <p>Pure math over a bounded ring of samples. The bridge feeds it the
 * enemy's live {@code getAttackCooldownProgress} each tick and drops it when
 * the target changes.
 */
public final class EnemyChargeTracker {

    private final ArrayDeque<Float> samples = new ArrayDeque<>(DefenseRhythm.PREDICT_SAMPLE_TICKS + 1);

    private int trackedEntityId = Integer.MIN_VALUE;
    private boolean swung;

    /**
     * Records one observation for a target. Resets the history when the
     * entity id changes.
     */
    public void observe(int entityId, float charge) {
        if (entityId != trackedEntityId) {
            samples.clear();
            trackedEntityId = entityId;
            swung = false;
        }

        float clamped = Math.clamp(charge, 0.0f, 1.0f);
        if (samples.isEmpty()) {
            swung = false;
        } else {
            float previous = samples.peekLast();
            swung = previous - clamped >= DefenseRhythm.SWING_DROP;
        }
        samples.addLast(clamped);
        while (samples.size() > DefenseRhythm.PREDICT_SAMPLE_TICKS) {
            samples.removeFirst();
        }
    }

    /** True once at least one sample exists for the tracked entity. */
    public boolean tracking() {
        return !samples.isEmpty();
    }

    /** The most recent observed charge, {@code 0} with no samples. */
    public float last() {
        Float last = samples.peekLast();
        return last == null ? 0.0f : last;
    }

    /** Charge change per tick across the sample window; {@code 0} with one sample. */
    public float slope() {
        if (samples.size() < 2) {
            return 0.0f;
        }
        float first = samples.peekFirst();
        float last = samples.peekLast();
        return (last - first) / (samples.size() - 1);
    }

    /** Charge projected {@code leadTicks} ahead, clamped to {@code [0, 1]}. */
    public float predicted(int leadTicks) {
        return Math.clamp(last() + slope() * leadTicks, 0.0f, 1.0f);
    }

    /** True when the last observation shows the enemy spent a swing. */
    public boolean swung() {
        return swung;
    }

    public int getTrackedEntityId() {
        return tracking() ? trackedEntityId : Integer.MIN_VALUE;
    }

    /** Drops all samples; call on target loss and respawn. */
    public void reset() {
        samples.clear();
        trackedEntityId = Integer.MIN_VALUE;
        swung = false;
    }
}
