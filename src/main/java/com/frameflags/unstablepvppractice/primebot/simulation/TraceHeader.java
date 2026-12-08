package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.List;

/**
 * First line of a trace: what ran, on which server tick, with which bots.
 *
 * <p>{@code serverTick} is absolute and diagnostic only. Every other line uses
 * a relative tick, so a trace can be compared across servers and restarts.
 *
 * @param version    trace schema version
 * @param scenarioId scenario id that produced the trace
 * @param serverTick server tick the run started on
 * @param bots       spawn declaration, in scenario order
 */
public record TraceHeader(int version, String scenarioId, long serverTick, List<TraceBot> bots)
        implements TraceLine {

    public TraceHeader {
        bots = List.copyOf(bots);
    }
}
