package com.frameflags.unstablepvppractice.primebot.simulation;

/**
 * A bot-versus-bot damage event, in engine order.
 *
 * <p>Damage is recorded for diagnosis only. Expectations never compare it, so a
 * vanilla armour or enchantment change cannot fail a scenario.
 *
 * @param tick     relative tick the damage landed
 * @param attacker attacking bot name
 * @param victim   damaged bot name
 * @param damage   amount actually taken after armour and effects
 */
public record TraceHit(int tick, String attacker, String victim, double damage) implements TraceLine {
}
