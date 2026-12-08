package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.ArrayList;
import java.util.List;

/**
 * Step-through cursor over a saved trace.
 *
 * <p>{@code stateAt} and {@code hitsThrough} answer "what did the fight look
 * like by tick N"; {@code next}/{@code previous} walk one tick at a time for
 * the command front end. The cursor clamps at both ends instead of throwing,
 * because a user pressing enter past the last tick should just see the end.
 */
public final class TraceReplay {

    private final TraceHeader header;
    private final List<TraceTick> ticks;
    private final List<TraceHit> hits;
    private final TraceEnd end;
    private int cursor;

    public TraceReplay(List<TraceLine> lines) {
        TraceHeader foundHeader = null;
        List<TraceTick> foundTicks = new ArrayList<>();
        List<TraceHit> foundHits = new ArrayList<>();
        TraceEnd foundEnd = null;
        for (TraceLine line : lines) {
            switch (line) {
                case TraceHeader traceHeader -> foundHeader = traceHeader;
                case TraceTick tick -> foundTicks.add(tick);
                case TraceHit hit -> foundHits.add(hit);
                case TraceEnd traceEnd -> foundEnd = traceEnd;
            }
        }
        if (foundHeader == null) {
            throw new IllegalArgumentException("trace has no header");
        }
        foundTicks.sort((a, b) -> Integer.compare(a.tick(), b.tick()));
        foundHits.sort((a, b) -> Integer.compare(a.tick(), b.tick()));
        this.header = foundHeader;
        this.ticks = List.copyOf(foundTicks);
        this.hits = List.copyOf(foundHits);
        this.end = foundEnd;
    }

    public TraceHeader header() {
        return header;
    }

    public String scenario() {
        return header.scenarioId();
    }

    public List<TraceTick> ticks() {
        return ticks;
    }

    public List<TraceHit> hits() {
        return hits;
    }

    public TraceEnd end() {
        return end;
    }

    /** The latest bot snapshot at or before {@code tick}, or empty before the first tick. */
    public List<TraceBotState> stateAt(int tick) {
        TraceTick found = null;
        for (TraceTick candidate : ticks) {
            if (candidate.tick() > tick) {
                break;
            }
            found = candidate;
        }
        return found == null ? List.of() : found.bots();
    }

    /** Hits at or before {@code tick}, in engine order. */
    public List<TraceHit> hitsThrough(int tick) {
        List<TraceHit> result = new ArrayList<>();
        for (TraceHit hit : hits) {
            if (hit.tick() <= tick) {
                result.add(hit);
            }
        }
        return result;
    }

    /** Advances one tick, or stays on the last one. Returns null when the trace has no ticks. */
    public TraceTick next() {
        if (ticks.isEmpty()) {
            return null;
        }
        if (cursor < ticks.size()) {
            cursor++;
        }
        return ticks.get(cursor - 1);
    }

    /** Steps back one tick, or stays before the first one. Returns null when before the first tick. */
    public TraceTick previous() {
        if (cursor > 0) {
            cursor--;
        }
        return cursor == 0 ? null : ticks.get(cursor - 1);
    }

    public TraceTick current() {
        return cursor == 0 ? null : ticks.get(cursor - 1);
    }

    public int cursorTick() {
        return cursor == 0 ? 0 : ticks.get(cursor - 1).tick();
    }
}
