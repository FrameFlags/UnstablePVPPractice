package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Immutable, primitive-only snapshot for one clutch decision.
 *
 * @param intentClutch    the decision engine's plan is a fall/lava escape
 * @param onGround        the bot stands on ground
 * @param falling         airborne and descending
 * @param fallDistance    accumulated fall distance in blocks
 * @param groundDistance  blocks from the feet to the first ground below
 * @param inWater         the bot is already touching water
 * @param burning         on fire or standing in lava
 * @param hasWaterBucket  a terrain-clutch item (water bucket) is tracked
 * @param waterBucketSlot hotbar slot holding the water bucket, {@code -1} when absent
 * @param hasEmptyBucket  an empty bucket is tracked (the bucket after a placement)
 * @param emptyBucketSlot hotbar slot holding the empty bucket, {@code -1} when absent
 */
public record ClutchFacts(
    boolean intentClutch,
    boolean onGround,
    boolean falling,
    double fallDistance,
    double groundDistance,
    boolean inWater,
    boolean burning,
    boolean hasWaterBucket,
    int waterBucketSlot,
    boolean hasEmptyBucket,
    int emptyBucketSlot
) {
}
