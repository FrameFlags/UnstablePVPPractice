package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.Objects;

/**
 * One damage application observed during a tick.
 *
 * <p>VexBot drives its fake players with direct method calls, so its attacks
 * never reach Fabric's player callbacks. The damage stream is the only
 * server-observable proof that a hit landed, which is also why the mace timing
 * fix is learnable from it. {@code baseAmount} is the pre-armor value,
 * {@code amount} the applied value, and {@code blocked} says a shield ate it.
 * {@code attacker} is empty for environmental damage.
 */
public record DamageState(
        String attacker,
        String victim,
        float amount,
        float baseAmount,
        boolean blocked,
        String type) {

    public DamageState {
        Objects.requireNonNull(attacker, "attacker");
        Objects.requireNonNull(victim, "victim");
        Objects.requireNonNull(type, "type");
        if (!Float.isFinite(amount) || !Float.isFinite(baseAmount)) {
            throw new IllegalArgumentException("damage amounts must be finite");
        }
        if (amount < 0.0f || baseAmount < 0.0f) {
            throw new IllegalArgumentException("damage amounts must be non-negative");
        }
    }
}
