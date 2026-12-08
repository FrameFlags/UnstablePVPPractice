package com.frameflags.unstablepvppractice.primebot.simulation;

import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One bot in a scenario: who it is, how it fights, where it starts.
 *
 * <p>Offsets are relative to the run origin and are {@code [x, z]} only. Bots
 * always spawn on the arena floor one block up, the same convention every
 * GameTest uses, so a y offset would be a footgun rather than a feature.
 *
 * <p>The profile and kit ids are only shape-checked here. Whether they exist is
 * decided against the merged tuning registry at spawn time, which is the only
 * place that knows about saved config kits and pack overrides.
 *
 * @param name     player name, unique within the scenario
 * @param profileId tuning profile id resolved at spawn
 * @param kitId     kit id resolved at spawn
 * @param team      scoreboard team to join, {@code null} for teamless
 * @param health    starting max health and health
 * @param offsetX   x offset from the run origin, in blocks
 * @param offsetZ   z offset from the run origin, in blocks
 */
public record ScenarioBot(String name,
                          String profileId,
                          String kitId,
                          String team,
                          double health,
                          double offsetX,
                          double offsetZ) {

    public static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{1,16}");
    public static final Pattern TEAM_PATTERN = Pattern.compile("[A-Za-z0-9_.+-]{1,16}");

    public ScenarioBot {
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("bot name must match " + NAME_PATTERN.pattern() + ": " + name);
        }
        if (profileId == null || !BotProfile.ID_PATTERN.matcher(profileId).matches()) {
            throw new IllegalArgumentException("bot profile id is invalid: " + profileId);
        }
        if (kitId == null || !BotProfile.ID_PATTERN.matcher(kitId).matches()) {
            throw new IllegalArgumentException("bot kit id is invalid: " + kitId);
        }
        if (team != null && !TEAM_PATTERN.matcher(team).matches()) {
            throw new IllegalArgumentException("bot team is invalid: " + team);
        }
        if (!Double.isFinite(health) || health < 1.0 || health > 1024.0) {
            throw new IllegalArgumentException("bot health must be 1..1024: " + health);
        }
        if (!Double.isFinite(offsetX) || offsetX < -16.0 || offsetX > 16.0) {
            throw new IllegalArgumentException("bot offset x must be -16..16: " + offsetX);
        }
        if (!Double.isFinite(offsetZ) || offsetZ < -16.0 || offsetZ > 16.0) {
            throw new IllegalArgumentException("bot offset z must be -16..16: " + offsetZ);
        }
    }

    public boolean teamless() {
        return team == null;
    }
}
