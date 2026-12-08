package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * The consumable decision: one pure function from {@link ConsumeFacts} to a
 * {@link ConsumePlan}.
 *
 * <p>Rules:
 *
 * <ol>
 *   <li>a hurt bot finishes a bite that already started, even after the intent
 *       is gone; an unhurt bot aborts so it is not caught chewing,</li>
 *   <li>critical health with a splash heal and the enemy at point-blank:
 *       throw it at the feet (instant, no windup) - even without the
 *       CONSUME intent, because that score never wins mid-brawl,</li>
 *   <li>eat or drink while hurt or hungry; a hunger-only bite needs enough
 *       space, while a hurt bite starts at any distance because vanilla damage
 *       does not cancel the use,</li>
 *   <li>top up in the proactive band - between {@code LOW_HP} and
 *       {@code PROACTIVE_EAT_HP} - but only with the same space a hunger bite
 *       needs. A player banks the absorption before re-entering; he does not
 *       eat the apple while trading,</li>
 *   <li>an enemy closing inside {@code PANIC_DISTANCE} aborts a bite that is
 *       not driven by health,</li>
 *   <li>respect the post-meal cooldown.</li>
 * </ol>
 */
public final class ConsumeSolver {

    private ConsumeSolver() {}

    /**
     * Solves the consumable plan for one tick.
     *
     * @param facts immutable inputs for this tick
     * @return the plan to apply
     */
    public static ConsumePlan solve(ConsumeFacts facts) {
        boolean hurt = facts.health() <= DefenseRhythm.LOW_HP;

        if (!facts.intentConsume()) {
            // The cornered splash is the one action that does not wait for
            // the CONSUME intent: it is instant, and at point-blank the
            // sustain score never beats the fight. Eating still needs the
            // intent to start - it is a commitment, not a twitch - but a
            // hurt bot keeps a bite it already started, because the damage
            // will not stop the use and backing out wastes the windup.
            boolean cornered = facts.health() <= DefenseRhythm.SPLASH_HEAL_HP
                    && facts.hasSplashHeal()
                    && facts.cooldownTicks() <= 0
                    && facts.threatDistance() <= DefenseRhythm.SPLASH_THROW_RANGE;
            if (cornered) {
                return new ConsumePlan(ConsumePlan.Action.SPLASH_SELF, facts.splashSlot());
            }
            if (facts.usingItem()) {
                return hurt ? ConsumePlan.NONE : ConsumePlan.ABORT;
            }
            return ConsumePlan.NONE;
        }

        if (facts.usingItem()) {
            if (!hurt && facts.threatDistance() < DefenseRhythm.PANIC_DISTANCE) {
                return ConsumePlan.ABORT;
            }
            return ConsumePlan.NONE;
        }

        if (facts.cooldownTicks() > 0) {
            return ConsumePlan.NONE;
        }

        boolean cornered = facts.health() <= DefenseRhythm.SPLASH_HEAL_HP
                && facts.hasSplashHeal()
                && facts.threatDistance() <= DefenseRhythm.SPLASH_THROW_RANGE;
        if (cornered) {
            return new ConsumePlan(ConsumePlan.Action.SPLASH_SELF, facts.splashSlot());
        }

        boolean hungry = facts.foodLevel() <= DefenseRhythm.HUNGRY_FOOD;
        // The proactive band: hurt enough to be worth an apple, not hurt enough
        // that eating under pressure is the lesser evil. It shares the space
        // gate below with a hunger bite, which is what keeps it out of a trade.
        boolean toppingUp = facts.health() <= DefenseRhythm.PROACTIVE_EAT_HP;
        if (!hurt && !hungry && !toppingUp) {
            return ConsumePlan.NONE;
        }
        if (!facts.hasHealItem()) {
            return ConsumePlan.NONE;
        }
        if (!hurt && facts.threatDistance() < DefenseRhythm.EAT_MIN_DISTANCE) {
            return ConsumePlan.NONE;
        }
        return new ConsumePlan(ConsumePlan.Action.EAT, facts.healSlot());
    }
}
