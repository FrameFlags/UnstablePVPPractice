package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.List;

/**
 * One relative tick of the run, after the engine finished ticking.
 *
 * @param tick relative tick, 1-based
 * @param bots every scenario bot's state, in scenario order
 */
public record TraceTick(int tick, List<TraceBotState> bots) implements TraceLine {

    public TraceTick {
        bots = List.copyOf(bots);
    }
}
