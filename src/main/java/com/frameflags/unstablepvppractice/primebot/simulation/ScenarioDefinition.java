package com.frameflags.unstablepvppractice.primebot.simulation;

import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * One complete combat scenario: the bots, the window, and what must happen.
 *
 * <p>Cross-file invariants (globally unique bot names, unique scenario ids) are
 * deliberately not enforced here; one definition cannot see its siblings. The
 * loader owns those.
 *
 * @param id          scenario id, must equal the filename
 * @param description one-line human summary, {@code null} when absent
 * @param maxTicks    how long the run lasts, always the full window
 * @param bots        two to twenty bots, unique names
 * @param expectation exact hits and final goals
 */
public record ScenarioDefinition(String id,
                                 String description,
                                 int maxTicks,
                                 List<ScenarioBot> bots,
                                 ScenarioExpectation expectation) {

    public static final int MIN_TICKS = 10;
    public static final int MAX_TICKS = 6000;
    public static final int MIN_BOTS = 2;
    public static final int MAX_BOTS = 20;

    public ScenarioDefinition {
        if (id == null || !BotProfile.ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("scenario id is invalid: " + id);
        }
        if (maxTicks < MIN_TICKS || maxTicks > MAX_TICKS) {
            throw new IllegalArgumentException(
                    "scenario max_ticks must be " + MIN_TICKS + ".." + MAX_TICKS + ": " + maxTicks);
        }
        bots = List.copyOf(bots);
        if (bots.size() < MIN_BOTS || bots.size() > MAX_BOTS) {
            throw new IllegalArgumentException(
                    "scenario must declare " + MIN_BOTS + ".." + MAX_BOTS + " bots: " + bots.size());
        }
        Set<String> names = new HashSet<>();
        for (ScenarioBot bot : bots) {
            if (!names.add(bot.name())) {
                throw new IllegalArgumentException("duplicate bot name: " + bot.name());
            }
        }
        Objects.requireNonNull(expectation, "expectation");

        List<ExpectedHit> sorted = new ArrayList<>(expectation.hits());
        sorted.sort(Comparator.comparingInt(ExpectedHit::tick));
        for (ExpectedHit hit : sorted) {
            if (hit.tick() > maxTicks) {
                throw new IllegalArgumentException(
                        "hit tick " + hit.tick() + " is outside 1.." + maxTicks);
            }
            if (!names.contains(hit.attacker())) {
                throw new IllegalArgumentException("hit names undeclared attacker: " + hit.attacker());
            }
            if (!names.contains(hit.victim())) {
                throw new IllegalArgumentException("hit names undeclared victim: " + hit.victim());
            }
        }
        for (Map.Entry<String, String> goal : expectation.finalGoals().entrySet()) {
            if (!names.contains(goal.getKey())) {
                throw new IllegalArgumentException("final goal names undeclared bot: " + goal.getKey());
            }
            try {
                GoalType.valueOf(goal.getValue());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "final goal for " + goal.getKey() + " is not a GoalType: " + goal.getValue());
            }
        }
        expectation = new ScenarioExpectation(sorted, expectation.finalGoals());
    }

    public ScenarioBot bot(String name) {
        for (ScenarioBot bot : bots) {
            if (bot.name().equals(name)) {
                return bot;
            }
        }
        return null;
    }
}
