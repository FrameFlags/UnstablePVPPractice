package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * What the water-bucket clutch should do this tick.
 *
 * @param action  the clutch step to execute
 * @param slot    hotbar slot to select before executing, {@code -1} for none
 */
public record ClutchPlan(Action action, int slot) {

    /** The clutch step set: nothing, place the water, fish it back up. */
    public enum Action {
        NONE,
        PLACE_WATER,
        PICKUP_WATER
    }

    public static final ClutchPlan NONE = new ClutchPlan(Action.NONE, -1);

    public boolean placesWater() {
        return action == Action.PLACE_WATER;
    }

    public boolean picksUpWater() {
        return action == Action.PICKUP_WATER;
    }
}
