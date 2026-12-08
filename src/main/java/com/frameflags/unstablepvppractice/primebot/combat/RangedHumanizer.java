package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

import java.util.Objects;
import java.util.Random;

/**
 * Execution noise for one bot's ranged controller.
 *
 * <p>One yaw/pitch offset is rolled per engagement, not per tick. A bow holds
 * its draw for 20 ticks and the release gate waits for the look vector to
 * converge on the commanded angle; re-rolling every tick would wobble the hold
 * by twice the configured error and the gate would never settle. A human
 * corrects the hold between shots, not the hand during one.
 *
 * <p>Seeded from the bot's offline UUID, like {@link MeleeHumanizer}, so a
 * name and world seed replay the same fight. Zero aim error returns the exact
 * solution without consuming the random stream, which keeps the PERFECT
 * profile bit-for-bit identical to the pre-humanization controller.
 */
public final class RangedHumanizer {

    private final HumanizationSettings settings;
    private final long seed;
    private final Random random;

    private int targetId = Integer.MIN_VALUE;
    private float yawOffset;
    private float pitchOffset;

    public RangedHumanizer(HumanizationSettings settings, long seed) {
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
     * Starts or continues an engagement. A new target rolls a fresh offset;
     * the same target keeps the current hold.
     */
    public void observeTarget(int entityId) {
        if (entityId != targetId) {
            targetId = entityId;
            rollOffset();
        }
    }

    public void clearTarget() {
        targetId = Integer.MIN_VALUE;
    }

    /** Applies the current hold to a solved shot. */
    public RangedTrajectory.Aim aim(RangedTrajectory.Aim ideal) {
        Objects.requireNonNull(ideal, "ideal");
        if (settings.aimErrorDegrees() <= 0.0) {
            return ideal;
        }
        RotationMath.Rotation rotation =
                new RotationMath.Rotation(ideal.yaw() + yawOffset, ideal.pitch() + pitchOffset);
        return new RangedTrajectory.Aim(
                rotation.yaw(), rotation.pitch(), ideal.leadPoint(), ideal.flightTicks());
    }

    /** A shot left the bow or crossbow; the next one gets a fresh hold. */
    public void onShot() {
        rollOffset();
    }

    /** Reseeds the stream and drops target state, for respawn and destroy. */
    public void reset() {
        random.setSeed(seed);
        clearTarget();
        yawOffset = 0.0f;
        pitchOffset = 0.0f;
    }

    private void rollOffset() {
        double amount = settings.aimErrorDegrees();
        if (amount <= 0.0) {
            yawOffset = 0.0f;
            pitchOffset = 0.0f;
            return;
        }
        yawOffset = (float) ((random.nextDouble() * 2.0 - 1.0) * amount);
        pitchOffset = (float) ((random.nextDouble() * 2.0 - 1.0) * amount);
    }
}
