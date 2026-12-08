package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * A decoded recording plus the checks that matter to a trainer.
 *
 * <p>{@link #gaps()} is per participant: a player who joins halfway through a
 * session has no samples before joining, which is a late start, not a missing
 * tick. Once a participant's first sample appears, every following sample for
 * that name must be the next tick.
 */
public record Recording(
        RecordingHeader header,
        List<CombatSample> samples,
        RecordingFooter footer) {

    public Recording {
        Objects.requireNonNull(header, "header");
        samples = List.copyOf(samples);
        Objects.requireNonNull(footer, "footer");
    }

    /** Groups samples by participant name, preserving file order. */
    public Map<String, List<CombatSample>> byParticipant() {
        Map<String, List<CombatSample>> grouped = new LinkedHashMap<>();
        for (CombatSample sample : samples) {
            grouped.computeIfAbsent(sample.name(), key -> new ArrayList<>()).add(sample);
        }
        return grouped;
    }

    /**
     * Returns one description per tick discontinuity.
     *
     * <p>Duplicate ticks count as a discontinuity too: two rows for the same
     * tick cannot both be the state the action was chosen from.
     */
    public List<String> gaps() {
        Map<String, List<Integer>> ticksByName = new TreeMap<>();
        for (CombatSample sample : samples) {
            ticksByName.computeIfAbsent(sample.name(), key -> new ArrayList<>())
                    .add(sample.tick());
        }
        List<String> gaps = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> entry : ticksByName.entrySet()) {
            List<Integer> ticks = entry.getValue();
            ticks.sort(Integer::compareTo);
            int previous = ticks.get(0);
            for (int i = 1; i < ticks.size(); i++) {
                int current = ticks.get(i);
                if (current != previous + 1) {
                    gaps.add(entry.getKey() + ": " + previous + " -> " + current);
                }
                previous = current;
            }
        }
        return gaps;
    }
}
