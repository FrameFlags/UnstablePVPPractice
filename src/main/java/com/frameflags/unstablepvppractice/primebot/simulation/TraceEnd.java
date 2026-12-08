package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * Last line of a trace: the final decision of every bot.
 *
 * <p>Final goals catch the regression shape where the fight still trades hits
 * but the loser has stopped pursuing, which hit timing alone would miss.
 *
 * @param tick       last relative tick of the run
 * @param finalGoals bot name to {@code GoalType} name
 */
public record TraceEnd(int tick, Map<String, String> finalGoals) implements TraceLine {

    public TraceEnd {
        // Map.copyOf loses iteration order, and the trace body is compared
        // across launches, so keep the sorted view the runner passes in.
        finalGoals = Collections.unmodifiableMap(new TreeMap<>(finalGoals));
    }
}
