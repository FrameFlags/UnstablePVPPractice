package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.decision.UtilityCurve;

/**
 * The melee rhythm solver: one pure function from {@link MeleeFacts} plus a
 * {@link WTapLatch} to a {@link MeleePlan}.
 *
 * <p>Decision order mirrors the reference sword controller's exchange logic,
 * expressed as arithmetic rather than sequential rules:
 *
 * <ol>
 *   <li>spacing: proportional advance from {@code 1.8} up to the {@code 2.7}
 *       leash, back off under {@code 0.8},</li>
 *   <li>W-tap: sprint released while a falling crit is being lined up, held
 *       through a grounded combo swing so it lands as a sprint hit,</li>
 *   <li>swing: falling at {@code >= 0.95} charge (crit) or grounded at full
 *       charge (combo), aimed, in range, in sight, and only while the target
 *       is outside its damage-immunity window so no swing is ever wasted.
 *       Vanilla reach ignores walls; a human does not swing at a body it
 *       cannot see,</li>
 *   <li>jump-reset: grounded, {@code >= 0.85} charge, inside {@code 3.5},
 *       aimed, cooldown elapsed, target hittable,</li>
 *   <li>friendly-fire guard: any non-hostile in the cone blocks swing and
 *       jump.</li>
 * </ol>
 */
public final class MeleeRhythmSolver {

    private MeleeRhythmSolver() {}

    /**
     * Solves the melee plan for one tick. Always advances the latch.
     *
     * @param facts immutable inputs for this tick
     * @param latch the bot's W-tap latch (mutated)
     * @return the plan to apply
     */
    public static MeleePlan solve(MeleeFacts facts, WTapLatch latch) {
        return solve(facts, latch, false, false);
    }

    /**
     * Solves the melee plan with defensive modifiers.
     *
     * @param shieldRaised   the bot's own guard is up, so the hand holds a shield and no swing
     *                       may commit
     * @param guardWindow    the shield-break sequence has committed the axe swing; an early
     *                       axe swing may commit even after the target drops its guard
     * @return the plan to apply
     */
    public static MeleePlan solve(MeleeFacts facts, WTapLatch latch,
                                  boolean shieldRaised, boolean guardWindow) {
        return solve(facts, latch, shieldRaised, guardWindow, MeleeCadence.DEFAULT);
    }

    /**
     * Solves the melee plan with an explicit per-tick cadence. The legacy
     * overloads delegate here with {@link MeleeCadence#DEFAULT}, so their
     * arithmetic is unchanged.
     *
     * @param cadence charge thresholds for this tick
     */
    public static MeleePlan solve(MeleeFacts facts, WTapLatch latch,
                                  boolean shieldRaised, boolean guardWindow,
                                  MeleeCadence cadence) {
        if (cadence == null) {
            throw new IllegalArgumentException("cadence must not be null");
        }
        if (!facts.targetValid() || !facts.hasWeapon()) {
            latch.reset();
            return MeleePlan.IDLE;
        }

        float forward = forwardInput(facts.distance());
        boolean sprintAllowed = latch.update(facts.charge(), facts.distance());

        boolean aimOk = facts.facingDot() >= MeleeRhythm.FACING_DOT;
        boolean inRange = facts.distance() <= MeleeRhythm.ATTACK_RANGE;
        boolean armable = aimOk && inRange && facts.targetVulnerable();
        boolean critWindow = !facts.onGround()
            && facts.falling()
            && facts.charge() >= cadence.attackAt();
        boolean comboWindow = facts.onGround() && facts.charge() >= cadence.fullCharge();
        boolean breakWindow = guardWindow
            && facts.charge() >= cadence.guardSwingAt()
            && aimOk
            && inRange
            && facts.targetVulnerable();
        boolean attack = facts.targetVisible()
            && !shieldRaised
            && !facts.friendlyInCone()
            && ((armable && (critWindow || comboWindow)) || breakWindow);

        // A grounded full-charge swing is a sprint hit when the sprint input is
        // still held: vanilla adds knockback along the look vector, the space
        // that keeps a human's opponent out of its own swing. The W-tap still
        // gates the falling crit, which vanilla forbids while sprinting.
        boolean sprint = (sprintAllowed || (attack && comboWindow))
            && forward > 1.0e-4f && !shieldRaised && !guardWindow;

        boolean jump = !attack
            && !shieldRaised
            && !guardWindow
            && !facts.friendlyInCone()
            && facts.targetVulnerable()
            && facts.onGround()
            && facts.jumpCooldownTicks() <= 0
            && facts.charge() >= cadence.jumpCharge()
            && facts.distance() <= MeleeRhythm.JUMP_RANGE
            && facts.facingDot() >= MeleeRhythm.JUMP_FACING_DOT;

        boolean critExpected = attack && critWindow && !sprint;
        boolean friendlySuppressed = !attack
            && facts.friendlyInCone()
            && armable
            && (critWindow || comboWindow);

        return new MeleePlan(forward, sprint, jump, attack, critExpected, friendlySuppressed);
    }

    /**
     * Proportional spacing controller: {@code 0} at or inside the approach
     * distance, {@code 1} at the leash, linear in between, negative under the
     * face-hug floor.
     */
    static float forwardInput(double distance) {
        if (distance < MeleeRhythm.FACEHUG_DISTANCE) return MeleeRhythm.BACKOFF_INPUT;
        double span = MeleeRhythm.LEASH_DISTANCE - MeleeRhythm.APPROACH_DISTANCE;
        double ratio = (distance - MeleeRhythm.APPROACH_DISTANCE) / span;
        return (float) UtilityCurve.clamp01(ratio);
    }
}
