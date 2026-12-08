package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * What the shield should do this tick.
 *
 * @param action       the command for the raising hand
 * @param axeIncoming  the lower was forced by a shield-breaking swing, not by calm
 */
public record ShieldPlan(Action action, boolean axeIncoming) {

    /** The complete action set: nothing to do, raise, keep, or lower. */
    public enum Action {
        NONE,
        RAISE,
        KEEP,
        LOWER
    }

    public static final ShieldPlan NONE = new ShieldPlan(Action.NONE, false);
    public static final ShieldPlan KEEP = new ShieldPlan(Action.KEEP, false);
    public static final ShieldPlan LOWER = new ShieldPlan(Action.LOWER, false);

    /** Lower because a shield-breaking swing is incoming. */
    public static ShieldPlan lowerForAxe() {
        return new ShieldPlan(Action.LOWER, true);
    }

    /** Raise the guard. */
    public static ShieldPlan raise() {
        return new ShieldPlan(Action.RAISE, false);
    }

    public boolean shouldRaise() {
        return action == Action.RAISE;
    }

    public boolean shouldKeep() {
        return action == Action.KEEP;
    }

    public boolean shouldLower() {
        return action == Action.LOWER;
    }
}
