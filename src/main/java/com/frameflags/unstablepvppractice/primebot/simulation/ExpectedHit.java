package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.Objects;

/**
 * One bot-versus-bot hit the scenario expects, at an exact relative tick.
 *
 * <p>Only the tick and the pair are part of the contract. Damage amounts depend
 * on vanilla armour, enchantment and critical-hit maths that this mod does not
 * own, so freezing them would fail on an unrelated engine change.
 *
 * @param tick     relative tick, 1-based
 * @param attacker bot name that lands the hit
 * @param victim   bot name that takes it
 */
public record ExpectedHit(int tick, String attacker, String victim) {

    public ExpectedHit {
        if (tick < 1) {
            throw new IllegalArgumentException("hit tick must be positive: " + tick);
        }
        Objects.requireNonNull(attacker, "attacker");
        Objects.requireNonNull(victim, "victim");
        if (attacker.equals(victim)) {
            throw new IllegalArgumentException("hit cannot target its own attacker: " + attacker);
        }
    }
}
