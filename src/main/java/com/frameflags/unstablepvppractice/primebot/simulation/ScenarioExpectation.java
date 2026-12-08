package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.List;
import java.util.Map;

/**
 * What a scenario run must reproduce.
 *
 * <p>Hits are ordered by tick. Final goals are stored as {@code GoalType}
 * names so the model stays plain data; the parser has already validated them
 * against the enum.
 *
 * @param hits       every expected bot-versus-bot hit, in tick order
 * @param finalGoals bot name to expected {@code GoalType} name at the last tick
 */
public record ScenarioExpectation(List<ExpectedHit> hits, Map<String, String> finalGoals) {

    public ScenarioExpectation {
        hits = List.copyOf(hits);
        finalGoals = Map.copyOf(finalGoals);
    }

    public static ScenarioExpectation empty() {
        return new ScenarioExpectation(List.of(), Map.of());
    }
}
