package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.Objects;

/**
 * A bot declared in a trace header.
 *
 * @param name      player name
 * @param profileId tuning profile at spawn
 * @param kitId     kit at spawn
 * @param team      team name, {@code null} when teamless
 * @param maxHealth max health applied to the bot
 */
public record TraceBot(String name, String profileId, String kitId, String team, double maxHealth) {

    public TraceBot {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(profileId, "profileId");
        Objects.requireNonNull(kitId, "kitId");
    }
}
