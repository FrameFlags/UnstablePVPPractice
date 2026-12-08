package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Immutable, primitive-only snapshot for one shield decision.
 *
 * <p>Engine truth is used wherever it exists: {@code blocking} is the live
 * {@code LivingEntity.isBlocking()} result (which already accounts for the
 * item's {@code blockDelayTicks}), not a duplicated model of the component.
 *
 * @param targetValid              a live hostile target exists
 * @param hasShield                a defense-capable item is tracked in the hotbar
 * @param shieldUsable             the shield is not on item cooldown (axe-disabled)
 * @param blocking                 the engine currently reports an active block
 * @param distance                 distance to the target in blocks
 * @param predictedCharge          enemy attack charge projected {@code PREDICT_LEAD_TICKS} ahead
 * @param enemyThreat              the enemy is in range with a lethal projected swing
 * @param enemyWeaponBreaksShields the enemy holds a shield-breaking weapon
 * @param enemySwung               the enemy spent a swing since the previous tick
 * @param incomingMaceDive         the enemy is falling onto us with a smash weapon
 * @param diveDescending           the same descent geometry without the weapon gate
 */
public record ShieldFacts(
    boolean targetValid,
    boolean hasShield,
    boolean shieldUsable,
    boolean blocking,
    double distance,
    float predictedCharge,
    boolean enemyThreat,
    boolean enemyWeaponBreaksShields,
    boolean enemySwung,
    boolean incomingMaceDive,
    boolean diveDescending
) {
    public ShieldFacts {
        predictedCharge = Math.clamp(predictedCharge, 0.0f, 1.0f);
    }
}
