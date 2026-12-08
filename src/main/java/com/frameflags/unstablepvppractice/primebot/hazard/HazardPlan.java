package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Read-only output of {@link HazardSolver}.
 *
 * <p>{@code baseX/Y/Z} is the block the controller acts on. For placement
 * actions it is the cell that will hold the block (or the base the crystal
 * sits on); for detonation it is the live anchor block. Predicted damage is
 * kept for diagnostics, command output and the phase report; the controller
 * does not re-derive it.
 */
public record HazardPlan(
    HazardAction action,
    int baseX,
    int baseY,
    int baseZ,
    double predictedTargetDamage,
    double predictedSelfDamage
) {
    public HazardPlan {
        action = action == null ? HazardAction.NONE : action;
    }

    private static final HazardPlan NONE =
        new HazardPlan(HazardAction.NONE, 0, 0, 0, 0.0, 0.0);

    public static HazardPlan none() {
        return NONE;
    }

    public static HazardPlan of(HazardAction action, HazardCandidate base,
                                double targetDamage, double selfDamage) {
        return new HazardPlan(action, base.x(), base.y(), base.z(), targetDamage, selfDamage);
    }

    public static HazardPlan of(HazardAction action, int baseX, int baseY, int baseZ) {
        return new HazardPlan(action, baseX, baseY, baseZ, 0.0, 0.0);
    }

    public boolean isNone() {
        return action == HazardAction.NONE;
    }
}
