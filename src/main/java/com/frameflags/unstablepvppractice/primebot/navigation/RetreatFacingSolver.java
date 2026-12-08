package com.frameflags.unstablepvppractice.primebot.navigation;

/**
 * Body-relative movement inputs for a retreat that keeps an enemy in view.
 *
 * <p>A retreat is not a walk. Vanilla derives movement from the look vector, so
 * the controller's habit of aiming at the next waypoint and pressing forward
 * turns the body around; every tick of that retreat is a tick the melee gate
 * cannot swing, because the swing needs an aligned look. The measured cost on
 * the sustained-disengage path was 33 retreat ticks with a mean 78 degree yaw
 * error and a 180 degree worst case, while the bot still had a charged sword.
 *
 * <p>The fix is the input decomposition a human does without thinking: keep the
 * gaze on the threat and let `S` or `A`/`D` do the work. This class only
 * answers "which keys, given where the body already looks" - it never reads the
 * world, so every row is a unit test.
 *
 * <p>When the waypoint is far enough in front, turning is correct and cheaper
 * than walking backwards into terrain: the plan says so via
 * {@link FacingPlan#keepFacing()} = false and the caller falls back to aiming
 * at the waypoint.
 */
public final class RetreatFacingSolver {

    private RetreatFacingSolver() {}

    /**
     * Forward share above which the waypoint wins and the body turns.
     *
     * <p>At 0.55 the waypoint is within 57 degrees of the gaze, so a turn costs
     * at most a few ticks at the human turn rate and the route stays a normal
     * walk.
     */
    public static final double LEAVE_BACKPEDAL = 0.55;

    /**
     * Forward share below which a retreat starts backpedalling.
     *
     * <p>Separated from {@link #LEAVE_BACKPEDAL} on purpose. A retreat direction
     * parked near the gate - normal when the enemy sits almost perpendicular to
     * it - would otherwise flip the yaw between the enemy and the waypoint every
     * tick, and each flip is a full turn at the human turn rate.
     */
    public static final double ENTER_BACKPEDAL = 0.45;

    /**
     * Inputs in the body frame plus the decision that produced them.
     *
     * @param forward    vanilla forward input, negative is backpedal
     * @param strafe     vanilla sideways input, positive is left
     * @param keepFacing true when the caller must not re-aim the body
     */
    public record FacingPlan(float forward, float strafe, boolean keepFacing) {

        /** Turn to the waypoint: the caller's normal look-and-walk path. */
        public static final FacingPlan TURN = new FacingPlan(1.0f, 0.0f, false);    }

    /**
     * Decomposes the world-space direction to the next waypoint onto the body's
     * gaze and its left vector.
     *
     * @param bodyYaw      current body yaw in degrees, the gaze the enemy is on
     * @param dirX         world X of the direction to the waypoint
     * @param dirZ         world Z of the direction to the waypoint
     * @param backpedaling whether the previous tick was already a backpedal,
     *                     which is what makes the gate sticky
     */
    public static FacingPlan solve(float bodyYaw, double dirX, double dirZ, boolean backpedaling) {
        double length = Math.hypot(dirX, dirZ);
        if (length < 1.0e-6) {
            // Nothing to cover: hold the gaze, take no step.
            return new FacingPlan(0.0f, 0.0f, true);
        }
        double dx = dirX / length;
        double dz = dirZ / length;

        // Vanilla yaw: 0 is +Z, 90 is -X, so the gaze is (-sin, cos) and the
        // left hand is (cos, sin). Positive strafe is the left input.
        double yaw = Math.toRadians(bodyYaw);
        double lookX = -Math.sin(yaw);
        double lookZ = Math.cos(yaw);
        double leftX = Math.cos(yaw);
        double leftZ = Math.sin(yaw);

        double forward = dx * lookX + dz * lookZ;
        if (forward >= (backpedaling ? LEAVE_BACKPEDAL : ENTER_BACKPEDAL)) {
            return FacingPlan.TURN;
        }
        double strafe = dx * leftX + dz * leftZ;
        return new FacingPlan((float) forward, (float) strafe, true);
    }
}
