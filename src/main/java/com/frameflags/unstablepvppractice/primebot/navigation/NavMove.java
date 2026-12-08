package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Kind of traversal that produced a navigation step.
 *
 * <p>The move kind exists so the controller can time a jump or a swim pulse
 * without re-deriving geometry from two cells. Costs live in the solver.
 */
public enum NavMove {

    /** Straight horizontal step with a floor under the destination. */
    WALK,

    /** Diagonal horizontal step with both orthogonal neighbours open. */
    DIAGONAL,

    /** One block up onto a solid step. */
    STEP_UP,

    /** Fall of one or more blocks onto a lower floor. */
    DROP,

    /** Jump across one or two empty cells. */
    JUMP_GAP,

    /** Horizontal or vertical movement through water. */
    SWIM,

    /** Vertical movement on a ladder or vine. */
    CLIMB;

    /** True when the controller must press jump to execute this move. */
    public boolean requiresJump() {
        return this == STEP_UP || this == JUMP_GAP;
    }

    /** True when consecutive steps of this kind may be merged into one run. */
    public boolean smoothable() {
        return this == WALK || this == DIAGONAL || this == SWIM;
    }
}
