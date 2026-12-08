package com.frameflags.unstablepvppractice.primebot.actuation;

/**
 * Immutable constraints governing maximum angular turn speeds per tick.
 *
 * @param maxYawSpeed   maximum yaw change in degrees per tick (non-negative)
 * @param maxPitchSpeed maximum pitch change in degrees per tick (non-negative)
 */
public record RotationConstraints(float maxYawSpeed, float maxPitchSpeed) {

    public static final RotationConstraints INSTANT =
            new RotationConstraints(Float.MAX_VALUE, Float.MAX_VALUE);

    public static final RotationConstraints HUMAN_DEFAULT =
            new RotationConstraints(18.0f, 14.0f);

    public static final RotationConstraints SLOW_TURN =
            new RotationConstraints(8.0f, 6.0f);

    public RotationConstraints {
        if (maxYawSpeed < 0.0f) maxYawSpeed = 0.0f;
        if (maxPitchSpeed < 0.0f) maxPitchSpeed = 0.0f;
    }

    public static RotationConstraints of(float maxYawSpeed, float maxPitchSpeed) {
        return new RotationConstraints(maxYawSpeed, maxPitchSpeed);
    }

    public boolean isInstant() {
        return maxYawSpeed >= Float.MAX_VALUE && maxPitchSpeed >= Float.MAX_VALUE;
    }
}
