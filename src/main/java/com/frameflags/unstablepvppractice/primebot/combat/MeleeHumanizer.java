package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

import java.util.Objects;
import java.util.Random;

/**
 * Execution noise for one bot's melee controller.
 *
 * <p>Every source of randomness is seeded from the bot's offline UUID, so a
 * given name produces the same fight on a given world seed. The humanizer owns
 * target acquisition timing, aim jitter, cadence jitter and the deliberate
 * whiff roll; the controller decides what to do with those answers.
 *
 * <p>Reaction delay is counted per target entity id. A target that disappears
 * for a few ticks keeps the timer frozen: line of sight blinks constantly in
 * melee, and paying the full delay for every one-tick gap made the bot stand
 * still next to its opponent. Losing the target past the grace window clears
 * the timer, so a real re-acquire costs the full delay again.
 */
public final class MeleeHumanizer {

    /** Consecutive lost ticks a target survives before the reaction timer resets. */
    public static final int TARGET_GRACE_TICKS = 4;

    private final HumanizationSettings settings;
    private final long seed;
    private final Random random;

    private int targetId = Integer.MIN_VALUE;
    private int reactionTicks;
    private int lostTicks;

    public MeleeHumanizer(HumanizationSettings settings, long seed) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.seed = seed;
        this.random = new Random(seed);
    }

    public HumanizationSettings settings() {
        return settings;
    }

    public boolean isPerfect() {
        return settings.isPerfect();
    }

    /**
     * Starts or continues the reaction timer for the current target. The first
     * tick of a new target is never ready, which gives exactly
     * {@code reactionDelayTicks} ticks of hesitation.
     */
    public void observeTarget(int entityId) {
        lostTicks = 0;
        if (entityId != targetId) {
            targetId = entityId;
            reactionTicks = settings.reactionDelayTicks();
        } else if (reactionTicks > 0) {
            reactionTicks--;
        }
    }

    /**
     * Records one tick without a valid target. The timer stays frozen for
     * {@link #TARGET_GRACE_TICKS} ticks, then the target is dropped.
     */
    public void targetLost() {
        if (targetId == Integer.MIN_VALUE) {
            return;
        }
        if (++lostTicks > TARGET_GRACE_TICKS) {
            clearTarget();
        }
    }

    public void clearTarget() {
        targetId = Integer.MIN_VALUE;
        reactionTicks = 0;
        lostTicks = 0;
    }

    public boolean reactionReady() {
        return reactionTicks <= 0;
    }

    public int reactionTicksRemaining() {
        return Math.max(0, reactionTicks);
    }

    /** Uniform yaw and pitch error, clamped by {@link RotationMath.Rotation}. */
    public RotationMath.Rotation jitter(RotationMath.Rotation ideal) {
        Objects.requireNonNull(ideal, "ideal");
        double amount = settings.aimErrorDegrees();
        if (amount <= 0.0) {
            return ideal;
        }
        float yaw = ideal.yaw() + (float) ((random.nextDouble() * 2.0 - 1.0) * amount);
        float pitch = ideal.pitch() + (float) ((random.nextDouble() * 2.0 - 1.0) * amount);
        return new RotationMath.Rotation(yaw, pitch);
    }

    /** One deliberate miss roll, consumed only when a swing is already committed. */
    public boolean rollMiss() {
        return settings.missChance() > 0.0 && random.nextDouble() < settings.missChance();
    }

    /** A fresh cadence for this tick; zero jitter does not consume the stream. */
    public MeleeCadence cadence() {
        return MeleeCadence.sample(settings.cadenceJitter(), random);
    }

    /** Reseeds the stream and drops target state, for respawn and destroy. */
    public void reset() {
        random.setSeed(seed);
        clearTarget();
    }
}
