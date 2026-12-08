package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * What the consumable pass should do this tick.
 *
 * @param action the action to execute
 * @param slot   main-inventory slot to select or stage first, {@code -1} for
 *               none
 */
public record ConsumePlan(Action action, int slot) {

    /** The consumable action set. */
    public enum Action {
        NONE,
        /** Select the item and start eating/drinking; the engine finishes it. */
        EAT,
        /** Aim down and throw a splash heal at the feet. */
        SPLASH_SELF,
        /** Cancel an in-progress bite (or block) that is no longer wanted. */
        ABORT
    }

    public static final ConsumePlan NONE = new ConsumePlan(Action.NONE, -1);
    public static final ConsumePlan ABORT = new ConsumePlan(Action.ABORT, -1);

    public boolean eats() {
        return action == Action.EAT;
    }

    public boolean splashes() {
        return action == Action.SPLASH_SELF;
    }

    public boolean aborts() {
        return action == Action.ABORT;
    }
}
