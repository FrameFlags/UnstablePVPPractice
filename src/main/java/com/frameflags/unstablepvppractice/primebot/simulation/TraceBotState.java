package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.Objects;

/**
 * One bot's observable state at the end of a relative tick.
 *
 * @param name   player name
 * @param goal   selected {@code GoalType} name
 * @param health current health
 * @param x      x position relative to the run origin
 * @param y      y position relative to the run origin
 * @param z      z position relative to the run origin
 */
public record TraceBotState(String name, String goal, double health, double x, double y, double z) {

    public TraceBotState {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(goal, "goal");
    }
}
