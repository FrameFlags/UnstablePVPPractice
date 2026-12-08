package com.frameflags.unstablepvppractice.primebot.simulation;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What one scenario actually did, plus the expectation mismatches.
 *
 * @param scenarioId scenario that ran
 * @param hits       bot-versus-bot hits in engine order
 * @param finalGoals bot name to final {@code GoalType} name
 * @param tracePath  where the JSONL trace was written
 * @param mismatches empty when the run matched its expectations
 */
public record ScenarioResult(String scenarioId,
                             List<TraceHit> hits,
                             Map<String, String> finalGoals,
                             Path tracePath,
                             List<String> mismatches) {

    public ScenarioResult {
        hits = List.copyOf(hits);
        finalGoals = Map.copyOf(finalGoals);
        mismatches = List.copyOf(mismatches);
    }

    public boolean passed() {
        return mismatches.isEmpty();
    }
}
