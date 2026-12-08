package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.Objects;

/**
 * Per-tick hazard decision attached to a bot row.
 *
 * <p>{@code goal} is the decision winner that gated the hazard pass, and
 * {@code action} with {@code baseX/Y/Z} is the last plan the solver produced.
 * Keeping both is the point: a row where the goal still wins but the plan is
 * {@code NONE} is a solver veto, not a decision change, and the two were
 * indistinguishable in the live crystal mirror.
 *
 * <p>{@code denials} is the controller's running count of opponent crystals
 * popped by this bot. Older v3 rows omit it and the reader decodes them as
 * zero, so a dataset made before denial shipped stays readable. It is a
 * lifetime counter, not a per-tick flag: differencing consecutive bot rows
 * gives the tick that spent a swing on denial.
 *
 * <p>Bot rows only. Human and VexBot rows have no decision engine, so the
 * field is absent there.
 */
public record HazardState(
        String goal,
        String action,
        int baseX,
        int baseY,
        int baseZ,
        boolean pendingCrystal,
        long denials) {

    public HazardState {
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(action, "action");
        denials = Math.max(0L, denials);
    }
}
