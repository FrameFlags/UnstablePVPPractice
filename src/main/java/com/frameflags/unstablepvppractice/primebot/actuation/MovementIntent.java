package com.frameflags.unstablepvppractice.primebot.actuation;

import net.minecraft.util.math.MathHelper;

/**
 * Immutable representation of high-level continuous movement intent requested by a bot.
 *
 * <p>Values are continuous normalized floats {@code [-1.0, +1.0]} rather than binary booleans,
 * allowing subtle strafing, variable pacing, or analog controller simulation in future phases.
 *
 * <h2>Conventions</h2>
 * <ul>
 *   <li>{@code forward}: {@code +1.0} = maximum forward, {@code -1.0} = maximum backward.</li>
 *   <li>{@code strafe}: {@code +1.0} = maximum left, {@code -1.0} = maximum right (Minecraft convention).</li>
 *   <li>{@code sprint}: whether sprinting is requested.</li>
 *   <li>{@code sneak}: whether sneaking/crouching is requested.</li>
 *   <li>{@code jump}: whether continuous jumping (e.g. bunny-hopping) is held down.</li>
 * </ul>
 */
public record MovementIntent(
        float forward,
        float strafe,
        boolean sprint,
        boolean sneak,
        boolean jump
) {
    public static final MovementIntent NONE = new MovementIntent(0.0f, 0.0f, false, false, false);
    public static final MovementIntent FORWARD = new MovementIntent(1.0f, 0.0f, false, false, false);
    public static final MovementIntent SPRINT_FORWARD = new MovementIntent(1.0f, 0.0f, true, false, false);
    public static final MovementIntent BACKWARD = new MovementIntent(-1.0f, 0.0f, false, false, false);
    public static final MovementIntent STRAFE_LEFT = new MovementIntent(0.0f, 1.0f, false, false, false);
    public static final MovementIntent STRAFE_RIGHT = new MovementIntent(0.0f, -1.0f, false, false, false);

    public MovementIntent {
        forward = MathHelper.clamp(forward, -1.0f, 1.0f);
        strafe = MathHelper.clamp(strafe, -1.0f, 1.0f);
    }

    public static MovementIntent of(float forward, float strafe) {
        return new MovementIntent(forward, strafe, false, false, false);
    }

    public static MovementIntent of(float forward, float strafe, boolean sprint, boolean sneak) {
        return new MovementIntent(forward, strafe, sprint, sneak, false);
    }

    public MovementIntent withSprint(boolean sprint) {
        return new MovementIntent(this.forward, this.strafe, sprint, this.sneak, this.jump);
    }

    public MovementIntent withSneak(boolean sneak) {
        return new MovementIntent(this.forward, this.strafe, this.sprint, sneak, this.jump);
    }

    public MovementIntent withJump(boolean jump) {
        return new MovementIntent(this.forward, this.strafe, this.sprint, this.sneak, jump);
    }

    public boolean isMoving() {
        return Math.abs(forward) > 1e-4f || Math.abs(strafe) > 1e-4f;
    }
}
