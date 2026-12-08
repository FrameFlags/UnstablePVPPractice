package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * What the offhand totem pass should do this tick.
 *
 * @param action the action to execute
 * @param slot   main inventory slot to swap into the offhand, {@code -1} for none
 */
public record TotemPlan(Action action, int slot) {

    /** The totem action set. */
    public enum Action {
        NONE,
        /** A death-protection item is already in the offhand; leave it there. */
        HOLD,
        /** Move the carried totem into the empty offhand. */
        SWAP
    }

    public static final TotemPlan NONE = new TotemPlan(Action.NONE, -1);
    public static final TotemPlan HOLD = new TotemPlan(Action.HOLD, -1);

    public boolean swaps() {
        return action == Action.SWAP;
    }

    public boolean holds() {
        return action == Action.HOLD;
    }
}
