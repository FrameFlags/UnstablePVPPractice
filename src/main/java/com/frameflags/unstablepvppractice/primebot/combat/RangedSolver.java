package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure ranged execution rows.
 *
 * <p>One plan per tick from primitive facts. No Minecraft types, no entity
 * reads, no state: the controller owns the bow/crossbow lifecycle, this class
 * only decides what the next tick should do.
 *
 * <p>The release gate is the important row. A bow can hold a full draw
 * forever, and a crossbow stays charged, so there is no cost to waiting one
 * more tick for the rotation actuator to finish converging. Firing early
 * throws the projectile along the old look vector.
 */
public final class RangedSolver {

    private RangedSolver() {}

    /** Decides the next tick of ranged execution. */
    public static RangedPlan solve(RangedFacts facts) {
        if (facts == null) return RangedPlan.IDLE;
        if (!facts.hasTarget() || facts.weapon() == RangedWeapon.NONE) {
            return facts.usingRanged() ? RangedPlan.CANCEL : RangedPlan.IDLE;
        }
        if (!facts.canShoot()) {
            return facts.usingRanged() ? RangedPlan.CANCEL : RangedPlan.IDLE;
        }
        return switch (facts.weapon()) {
            case BOW -> solveBow(facts);
            case CROSSBOW -> solveCrossbow(facts);
            case NONE -> RangedPlan.IDLE;
        };
    }

    private static RangedPlan solveBow(RangedFacts facts) {
        if (!facts.usingRanged()) {
            return withMovement(RangedPlan.DRAW, facts);
        }
        if (facts.useTicks() < RangedRhythm.BOW_DRAW_TICKS) {
            return RangedPlan.IDLE;
        }
        if (facts.aimDot() < RangedRhythm.AIM_DOT) {
            return RangedPlan.IDLE;
        }
        return RangedPlan.RELEASE;
    }

    private static RangedPlan solveCrossbow(RangedFacts facts) {
        if (facts.usingRanged()) {
            // Vanilla loads in usageTick on the tick the pull completes, and
            // the controller runs before that tick. Releasing on useTicks ==
            // pull would cancel the load before CHARGED_PROJECTILES is set, so
            // the only safe release signal is the charged flag itself.
            // Loading sets the component but leaves the active item in place;
            // clear the use first, then fire through CrossbowItem.use.
            return facts.charged() ? RangedPlan.RELEASE : RangedPlan.IDLE;
        }
        if (facts.charged()) {
            return facts.aimDot() >= RangedRhythm.AIM_DOT ? RangedPlan.FIRE : RangedPlan.IDLE;
        }
        return withMovement(RangedPlan.DRAW, facts);
    }

    /**
     * Band correction only runs while the item is idle. Moving during a draw
     * is wasted input: the arrow inherits no shooter velocity, so a stable
     * platform is strictly better.
     */
    private static RangedPlan withMovement(RangedPlan plan, RangedFacts facts) {
        float forward = movement(facts.distance());
        if (forward == 0.0f) return plan;
        return new RangedPlan(forward, plan.draw(), plan.release(), plan.fire(), plan.clearUse(), true);
    }

    private static float movement(double distance) {
        if (distance < RangedRhythm.BAND_NEAR) return RangedRhythm.BACKPEDAL_INPUT;
        if (distance > RangedRhythm.BAND_FAR) return RangedRhythm.ADVANCE_INPUT;
        return 0.0f;
    }
}
