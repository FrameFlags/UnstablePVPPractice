package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.Objects;

/**
 * One active status effect on a recorded participant.
 *
 * <p>{@code id} is the registry id, such as {@code minecraft:speed}. The
 * recorder sorts effects by id before writing them so two runs of the same
 * state produce the same row even when the engine iterates its effect map in
 * a different order.
 *
 * <p>{@code durationTicks} is vanilla's remaining duration; {@code -1} means
 * infinite, which beacon and conduit effects use.
 */
public record EffectState(String id, int amplifier, int durationTicks) {

    public EffectState {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("effect id must not be blank");
        }
        if (amplifier < 0) {
            throw new IllegalArgumentException(
                    "amplifier must be non-negative, got " + amplifier);
        }
        if (durationTicks < -1) {
            throw new IllegalArgumentException(
                    "durationTicks must be -1 or non-negative, got " + durationTicks);
        }
    }
}
