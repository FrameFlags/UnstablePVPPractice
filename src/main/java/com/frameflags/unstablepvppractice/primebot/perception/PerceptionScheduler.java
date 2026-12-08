package com.frameflags.unstablepvppractice.primebot.perception;

/**
 * Tiered scheduling manager for perception sensors.
 *
 * <p>Balancing reactivity with CPU overhead:
 * <ul>
 *   <li><b>Tier 1 (Every 1 tick):</b> Self vitals, kinematics, incoming projectiles, immediate threat evaluation.</li>
 *   <li><b>Tier 2 (Every 2 ticks):</b> Entity scanning, player detection, line-of-sight raycasts.</li>
 *   <li><b>Tier 3 (Every 5 ticks):</b> Environmental block survey, headroom/drop scan, stale track purging.</li>
 * </ul>
 */
public final class PerceptionScheduler {

    public static final int DEFAULT_TIER1_INTERVAL = 1;
    public static final int DEFAULT_TIER2_INTERVAL = 2;
    public static final int DEFAULT_TIER3_INTERVAL = 5;

    /**
     * Inside this radius entity scanning runs every tick. A player at melee or
     * short ranged distance can cross the bot's reach in under two ticks, and
     * the 10 Hz tier-2 cadence made target position and blocking state stale
     * exactly when they matter.
     */
    public static final double HOT_RANGE_BLOCKS = 16.0;

    private final int tier1Interval;
    private final int tier2Interval;
    private final int tier3Interval;

    public PerceptionScheduler() {
        this(DEFAULT_TIER1_INTERVAL, DEFAULT_TIER2_INTERVAL, DEFAULT_TIER3_INTERVAL);
    }

    public PerceptionScheduler(int tier1Interval, int tier2Interval, int tier3Interval) {
        this.tier1Interval = Math.max(1, tier1Interval);
        this.tier2Interval = Math.max(1, tier2Interval);
        this.tier3Interval = Math.max(1, tier3Interval);
    }

    public boolean shouldRunTier1(long tick) {
        return tick % tier1Interval == 0;
    }

    public boolean shouldRunTier2(long tick) {
        return tick % tier2Interval == 0;
    }

    /**
     * Tier 2 with a hot-range override: any player inside
     * {@link #HOT_RANGE_BLOCKS} forces an every-tick scan regardless of the
     * stored interval.
     */
    public boolean shouldRunTier2(long tick, double nearestPlayerDistanceSq) {
        return nearestPlayerDistanceSq <= HOT_RANGE_BLOCKS * HOT_RANGE_BLOCKS
                || shouldRunTier2(tick);
    }

    public boolean shouldRunTier3(long tick) {
        return tick % tier3Interval == 0;
    }

    public int getTier1Interval() {
        return tier1Interval;
    }

    public int getTier2Interval() {
        return tier2Interval;
    }

    public int getTier3Interval() {
        return tier3Interval;
    }
}
