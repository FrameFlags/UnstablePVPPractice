package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.List;
import java.util.Objects;

/**
 * The nearest other player as seen from the recorded player, in the recorded
 * player's frame.
 *
 * <p>Relative position and velocity are opponent minus self, so a model can
 * consume them without knowing the world origin. {@code yawError} is the
 * shortest signed turn from the player's current yaw to the opponent's eye,
 * and {@code pitchError} is the remaining pitch. Both are in degrees.
 *
 * <p>{@code offHandItem}, {@code usingItem} and {@code itemUseTicks} carry the
 * opponent's guard and consumable state. Without them a shield raise, a
 * potion drink and a lowered guard look identical to a model.
 *
 * <p>{@code regenTicks} is vanilla's hurt-window timer. A hit only lands when
 * the victim's value is at or below the melee regen window, so the field is
 * what makes a mace opening learnable instead of a guess.
 *
 * <p>{@link #NONE} is used when no other player is in range; every numeric
 * field is zero and the item id is empty, so a model sees a clear present
 * flag rather than stale data.
 */
public record OpponentState(
        boolean present,
        double relativeX,
        double relativeY,
        double relativeZ,
        double relativeVelocityX,
        double relativeVelocityY,
        double relativeVelocityZ,
        double distance,
        float yawError,
        float pitchError,
        float health,
        String heldItem,
        boolean blocking,
        boolean sprinting,
        boolean onGround,
        String offHandItem,
        float absorption,
        boolean usingItem,
        int itemUseTicks,
        int regenTicks,
        List<EffectState> effects) {

    public static final OpponentState NONE = new OpponentState(
            false, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
            0.0f, 0.0f, 0.0f, "", false, false, false,
            "", 0.0f, false, 0, 0, List.of());

    public OpponentState {
        Objects.requireNonNull(heldItem, "heldItem");
        Objects.requireNonNull(offHandItem, "offHandItem");
        Objects.requireNonNull(effects, "effects");
        if (absorption < 0.0f) {
            throw new IllegalArgumentException(
                    "absorption must be non-negative, got " + absorption);
        }
        if (itemUseTicks < 0) {
            throw new IllegalArgumentException(
                    "itemUseTicks must be non-negative, got " + itemUseTicks);
        }
        if (regenTicks < 0) {
            throw new IllegalArgumentException(
                    "regenTicks must be non-negative, got " + regenTicks);
        }
        for (EffectState effect : effects) {
            Objects.requireNonNull(effect, "effect");
        }
        effects = List.copyOf(effects);
    }
}
