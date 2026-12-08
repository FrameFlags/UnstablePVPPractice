package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compares a completed run against its scenario expectations.
 *
 * <p>The shipped expectation is a cross-launch contract, so it allows the
 * scheduling noise a fresh JVM introduces: a swing can land a few ticks late
 * when a chunk finishes loading on a different tick, and one marginal swing
 * can land in one launch and miss in the next. A simultaneous exchange can
 * also land one tick apart in the opposite order, so a matched pair of
 * events is recognised by identity before the slack is spent. Traces are
 * compared byte for byte within one launch by {@code ScenarioGameTest}, so
 * this tolerance does not hide nondeterminism.
 *
 * <p>Returns every mismatch instead of the first one, so a failing run names
 * each divergent event.
 */
public final class ExpectationVerifier {

    /** Cross-launch tick drift seen at a melee range boundary. */
    public static final int TICK_TOLERANCE = 6;

    /** One marginal swing may land in one launch and not the next. */
    public static final int HIT_SLACK = 1;

    /**
     * Final goals are a snapshot of one tick, and neighbouring plans flip at
     * the window edge (melee versus shield-break). A goal the bot settled on
     * within this many ticks of the end satisfies the expectation.
     */
    public static final int GOAL_TAIL_TICKS = 10;

    private ExpectationVerifier() {}

    public static List<String> compare(ScenarioExpectation expected, ScenarioResult actual) {
        return compare(expected, actual, Map.of());
    }

    /**
     * @param goalsNearEnd goals each bot selected in the last
     *                     {@link #GOAL_TAIL_TICKS} ticks, keyed by bot name
     */
    public static List<String> compare(ScenarioExpectation expected, ScenarioResult actual,
                                       Map<String, ? extends Set<String>> goalsNearEnd) {
        List<String> mismatches = new ArrayList<>();
        String scenario = actual.scenarioId();

        mismatches.addAll(compareHits(scenario, expected.hits(), actual.hits()));

        for (Map.Entry<String, String> entry : expected.finalGoals().entrySet()) {
            String got = actual.finalGoals().get(entry.getKey());
            if (entry.getValue().equals(got)) {
                continue;
            }
            Set<String> tail = goalsNearEnd.get(entry.getKey());
            if (tail != null && tail.contains(entry.getValue())) {
                continue;
            }
            mismatches.add(scenario + ": final goal " + entry.getKey()
                    + " expected " + entry.getValue()
                    + ", got " + (got == null ? "<missing>" : got));
        }
        return mismatches;
    }

    /**
     * Walks both hit lists in order, allowing one skipped event and a bounded
     * tick difference. A single skipped event covers the marginal swing; a
     * real regression moves or drops more than one.
     */
    private static List<String> compareHits(String scenario,
                                            List<ExpectedHit> expected,
                                            List<TraceHit> actual) {
        List<String> mismatches = new ArrayList<>();
        int i = 0;
        int j = 0;
        int tolerated = 0;
        int position = 1;

        while (i < expected.size() && j < actual.size()) {
            ExpectedHit want = expected.get(i);
            TraceHit got = actual.get(j);
            if (matches(want, got)) {
                i++;
                j++;
                position++;
                continue;
            }
            // A simultaneous exchange lands one tick apart in either order
            // between launches. Pair the two events by identity before
            // spending the slack, or the walk misaligns and blames a later hit.
            if (i + 1 < expected.size() && j + 1 < actual.size()
                    && matches(expected.get(i + 1), got)
                    && matches(want, actual.get(j + 1))) {
                i += 2;
                j += 2;
                position += 2;
                continue;
            }
            if (tolerated < HIT_SLACK) {
                // Swallow the event only when the neighbour realigns the
                // lists; an unexplained skip is a real divergence.
                boolean droppedExpectation = i + 1 < expected.size()
                        && matches(expected.get(i + 1), got);
                boolean extraActual = j + 1 < actual.size()
                        && matches(want, actual.get(j + 1));
                if (droppedExpectation) {
                    i++;
                    tolerated++;
                    position++;
                    continue;
                }
                if (extraActual) {
                    j++;
                    tolerated++;
                    position++;
                    continue;
                }
            }
            mismatches.add(scenario + ": hit " + position
                    + " expected tick " + want.tick() + " "
                    + want.attacker() + "->" + want.victim()
                    + ", got tick " + got.tick() + " "
                    + got.attacker() + "->" + got.victim());
            i++;
            j++;
            position++;
        }

        for (; i < expected.size(); i++) {
            ExpectedHit want = expected.get(i);
            if (tolerated < HIT_SLACK) {
                tolerated++;
                continue;
            }
            mismatches.add(scenario + ": missing expected hit tick " + want.tick()
                    + " " + want.attacker() + "->" + want.victim());
        }
        for (; j < actual.size(); j++) {
            TraceHit got = actual.get(j);
            if (tolerated < HIT_SLACK) {
                tolerated++;
                continue;
            }
            mismatches.add(scenario + ": unexpected hit tick " + got.tick()
                    + " " + got.attacker() + "->" + got.victim());
        }
        return mismatches;
    }

    private static boolean matches(ExpectedHit want, TraceHit got) {
        return want.attacker().equals(got.attacker())
                && want.victim().equals(got.victim())
                && Math.abs(want.tick() - got.tick()) <= TICK_TOLERANCE;
    }
}
