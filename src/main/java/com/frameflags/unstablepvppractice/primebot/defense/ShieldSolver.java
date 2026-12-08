package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * The shield decision: one pure function from {@link ShieldFacts} and a
 * {@link ShieldLatch} to a {@link ShieldPlan}.
 *
 * <p>Rules, in evaluation order:
 *
 * <ol>
 *   <li>no target, no shield, or a cooling-down shield: lower whatever is up
 *       and drop the latch,</li>
 *   <li>axe rule — an enemy holding a shield-breaking weapon with a projected
 *       charge at or above {@code SHIELD_DISABLE_ATTACK_AT} inside
 *       {@code SHIELD_RANGE} forces the guard down. Blocking that swing costs
 *       the shield for five seconds, so the guard is dropped first (this is
 *       the phase's hard acceptance rule),</li>
 *   <li>keep while the threat holds, the guard is under
 *       {@code MAX_BLOCK_TICKS}, or a minimum hold after absorbing a hit is
 *       still running,</li>
 *   <li>raise only after {@code SUSTAIN_TICKS} consecutive threat ticks, and
 *       never while the axe rule is firing,</li>
 *   <li>after any lower, {@code REBLOCK_COOLDOWN_TICKS} must elapse before the
 *       next raise.</li>
 * </ol>
 */
public final class ShieldSolver {

    private ShieldSolver() {}

    /**
     * Solves the shield plan for one tick. Always advances the latch.
     *
     * @param facts immutable inputs for this tick
     * @param latch the bot's cross-tick shield bookkeeping (mutated)
     * @return the plan to apply
     */
    public static ShieldPlan solve(ShieldFacts facts, ShieldLatch latch) {
        if (!facts.targetValid() || !facts.hasShield() || !facts.shieldUsable()) {
            boolean wasUp = facts.blocking();
            latch.reset();
            return wasUp ? ShieldPlan.LOWER : ShieldPlan.NONE;
        }

        boolean axeIncoming = facts.enemyWeaponBreaksShields()
                && facts.predictedCharge() >= DefenseRhythm.SHIELD_DISABLE_ATTACK_AT
                && facts.distance() <= DefenseRhythm.SHIELD_RANGE;

        boolean diveDetected = facts.incomingMaceDive();
        latch.tickDiveHold();
        if (diveDetected) {
            latch.onDiveDetected();
        } else if (latch.diveHeld() && facts.diveDescending()) {
            // The weapon swap hides the smash, but the fall is still coming
            // down on us; only an already-armed hold is extended this way.
            latch.onDiveDetected();
        }
        // The impact tick can already show the follow-up weapon, so the latch
        // keeps the dive live for a few ticks past the last detection.
        boolean diveIncoming = diveDetected || latch.diveHeld();
        boolean threatened = facts.enemyThreat() || diveIncoming;

        if (facts.blocking()) {
            latch.onBlockingTick(facts.enemySwung());
            boolean expired = latch.getRaisedTicks() >= DefenseRhythm.MAX_BLOCK_TICKS;
            // A dive outranks the max hold: losing the shield to a blocked
            // smash still beats eating the hit.
            boolean keep = !axeIncoming
                    && (latch.getMinHoldTicks() > 0
                        || (threatened && (!expired || diveIncoming)));
            if (keep) {
                return ShieldPlan.KEEP;
            }
            latch.onLower();
            return axeIncoming ? ShieldPlan.lowerForAxe() : ShieldPlan.LOWER;
        }

        latch.onNotBlockingTick();

        boolean raiseWanted = threatened && !axeIncoming && latch.reblockReady();
        if (!raiseWanted) {
            latch.clearThreatStreak();
            return ShieldPlan.NONE;
        }
        // A dive lands within a few ticks, so the sustain window would be too
        // late; the fall itself is the evidence.
        if (diveIncoming) {
            latch.onRaise();
            return ShieldPlan.raise();
        }
        latch.onThreatTick();
        if (!latch.sustains()) {
            return ShieldPlan.NONE;
        }
        latch.onRaise();
        return ShieldPlan.raise();
    }
}
