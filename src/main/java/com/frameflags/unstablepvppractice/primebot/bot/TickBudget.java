package com.frameflags.unstablepvppractice.primebot.bot;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Per-pass timing for the bot tick, accumulated on the server thread.
 *
 * <p>The twenty-bot benchmark reports the whole server tick, which includes
 * vanilla's entity, chunk and network work. This class answers the narrower
 * question the roadmap target always meant: how much of that tick is PrimeBot
 * itself. Six passes are timed with two {@code nanoTime()} calls each, so the
 * clock overhead is inside the number rather than subtracted from it.
 *
 * <p>Deliberately not a profiler: totals and maxima per pass, plus a tick
 * count. The benchmark already reports whole-tick percentiles, and an average
 * is enough to name the expensive pass. No ring buffer and no sampling thread,
 * because both would allocate on the hot path they are meant to measure.
 */
public final class TickBudget {

    /** The passes of {@code START_SERVER_TICK}, in execution order. */
    public enum Stage {
        PERCEPTION, DECISION, DEFENSE, COMBAT, NAVIGATION, ACTUATION
    }

    private static final Stage[] STAGES = Stage.values();

    private final long[] totalNanos = new long[STAGES.length];
    private final long[] maxNanos = new long[STAGES.length];
    private long ticks;

    /**
     * Adds one pass duration. A duration is measured with
     * {@link System#nanoTime()}, so it can never be negative on a sane clock;
     * a negative value is a wiring bug and is rejected loudly.
     */
    public void record(Stage stage, long nanos) {
        Objects.requireNonNull(stage, "stage");
        if (nanos < 0L) {
            throw new IllegalArgumentException("negative duration: " + nanos);
        }
        int index = stage.ordinal();
        totalNanos[index] += nanos;
        if (nanos > maxNanos[index]) {
            maxNanos[index] = nanos;
        }
    }

    /** Closes one tick. Averages divide by this count, not by the records. */
    public void tick() {
        ticks++;
    }

    public long ticks() {
        return ticks;
    }

    public long totalNanos() {
        long sum = 0L;
        for (long nanos : totalNanos) {
            sum += nanos;
        }
        return sum;
    }

    /** Mean PrimeBot time per tick across all six passes, in milliseconds. */
    public double totalAverageMillis() {
        return ticks == 0L ? 0.0 : totalNanos() / (double) ticks / 1.0e6;
    }

    public double averageMillis(Stage stage) {
        return ticks == 0L ? 0.0 : totalNanos[stage.ordinal()] / (double) ticks / 1.0e6;
    }

    public double maxMillis(Stage stage) {
        return maxNanos[stage.ordinal()] / 1.0e6;
    }

    public void reset() {
        Arrays.fill(totalNanos, 0L);
        Arrays.fill(maxNanos, 0L);
        ticks = 0L;
    }

    /**
     * One log line, e.g. {@code passes=200 total=3.120ms perception=1.800ms ...}.
     * Stage order is the enum order so two runs can be diffed by eye.
     */
    public String format() {
        StringBuilder line = new StringBuilder(128);
        line.append("passes=").append(ticks)
                .append(" total=").append(fixed(totalAverageMillis())).append("ms");
        for (Stage stage : STAGES) {
            line.append(' ').append(stage.name().toLowerCase(Locale.ROOT))
                    .append('=').append(fixed(averageMillis(stage))).append("ms");
        }
        return line.toString();
    }

    private static String fixed(double millis) {
        return String.format(Locale.ROOT, "%.3f", millis);
    }
}
