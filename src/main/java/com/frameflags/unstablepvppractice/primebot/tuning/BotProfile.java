package com.frameflags.unstablepvppractice.primebot.tuning;

import com.frameflags.unstablepvppractice.primebot.decision.PlaystyleProfile;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One complete bot tuning profile: decision weights plus execution noise.
 *
 * <p>The id is the datapack filename and the string used by the spawn command.
 * Profiles are immutable; a {@code /reload} builds a new registry rather than
 * mutating an existing bot's profile.
 *
 * @param id           datapack id, e.g. {@code novice}
 * @param playstyle    goal weights and selector hysteresis
 * @param humanization aim/reaction/miss/cadence imperfection
 * @param bcAttack     let the cloned attack head veto rule swings (opt-in)
 */
public record BotProfile(String id,
                         PlaystyleProfile playstyle,
                         HumanizationSettings humanization,
                         boolean bcAttack) {

    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9_./-]+");

    /** Profiles that predate the BC gate stay rule-driven. */
    public BotProfile(String id,
                      PlaystyleProfile playstyle,
                      HumanizationSettings humanization) {
        this(id, playstyle, humanization, false);
    }

    public BotProfile {
        if (id == null || id.isBlank() || !ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "profile id must match " + ID_PATTERN.pattern() + ": " + id);
        }
        Objects.requireNonNull(playstyle, "playstyle");
        Objects.requireNonNull(humanization, "humanization");
    }

    /** A profile with the standard duelist weights and zero execution noise. */
    public static BotProfile of(String id) {
        return new BotProfile(id, PlaystyleProfile.defaults(), HumanizationSettings.PERFECT);
    }

    @Override
    public String toString() {
        return "BotProfile{id='" + id + "', humanization=" + humanization.describe() + '}';
    }
}
