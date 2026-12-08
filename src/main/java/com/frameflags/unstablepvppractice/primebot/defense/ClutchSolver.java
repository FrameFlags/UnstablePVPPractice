package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * The water-bucket clutch: one pure function from {@link ClutchFacts} and a
 * {@link ClutchLatch} to a {@link ClutchPlan}.
 *
 * <p>Rules:
 *
 * <ol>
 *   <li>only with a clutch intent and a tracked water bucket — without one the
 *       bot falls honestly and eats the landing,</li>
 *   <li>once placed: land in the water, then fish the source back up with the
 *       emptied bucket (the roadmap's "picking water up"), or give up after
 *       {@code CLUTCH_PICKUP_MAX_TICKS}. The intent only gates the placement:
 *       a spent bucket is always recovered, because the emergency that armed
 *       the clutch is gone the moment the fall distance resets on the water,</li>
 *   <li>the pickup waits for the landing to resolve — draining the source on
 *       the landing tick would take the water away exactly when the fall
 *       damage is computed,</li>
 *   <li>place when falling at or past {@code CLUTCH_MIN_FALL} and the ground
 *       is inside {@code CLUTCH_PLACE_BELOW} (and reach),</li>
 *   <li>fire or lava forces the same placement without a fall,</li>
 *   <li>the window is small on purpose: too early wastes the bucket, too late
 *       misses the ground.</li>
 * </ol>
 */
public final class ClutchSolver {

    private ClutchSolver() {}

    /**
     * Solves the clutch plan for one tick. Always advances the latch.
     *
     * @param facts immutable inputs for this tick
     * @param latch the bot's cross-tick clutch bookkeeping (mutated)
     * @return the plan to apply
     */
    public static ClutchPlan solve(ClutchFacts facts, ClutchLatch latch) {
        if (latch.placed()) {
            // A spent bucket owns the sequence from here: the fall distance resets on the
            // water, so the emergency intent is already gone by the time the bot lands.
            latch.tick();
            if (latch.pickupExpired()) {
                // The bucket never came back; stop fishing and fall back to normal play.
                latch.reset();
                return ClutchPlan.NONE;
            }
            if (facts.inWater() && facts.onGround() && facts.hasEmptyBucket()) {
                return new ClutchPlan(ClutchPlan.Action.PICKUP_WATER, facts.emptyBucketSlot());
            }
            if (!facts.inWater() && facts.onGround()) {
                // Landed without water: the placement missed, nothing left to do.
                latch.reset();
            }
            return ClutchPlan.NONE;
        }

        if (!facts.intentClutch() || !facts.hasWaterBucket()) {
            return ClutchPlan.NONE;
        }

        boolean inReach = facts.groundDistance() <= DefenseRhythm.CLUTCH_REACH;
        boolean fallWindow = facts.falling()
                && facts.fallDistance() >= DefenseRhythm.CLUTCH_MIN_FALL
                && facts.groundDistance() <= DefenseRhythm.CLUTCH_PLACE_BELOW;
        boolean fireWindow = facts.burning()
                && facts.groundDistance() <= DefenseRhythm.CLUTCH_PLACE_BELOW;
        if (inReach && (fallWindow || fireWindow)) {
            latch.onPlace();
            return new ClutchPlan(ClutchPlan.Action.PLACE_WATER, facts.waterBucketSlot());
        }
        return ClutchPlan.NONE;
    }
}
