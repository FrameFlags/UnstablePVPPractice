package com.frameflags.unstablepvppractice.primebot.actuation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Diagnostics utility for inspecting low-level actuation states without flooding logs.
 */
public final class ActuatorDiagnostics {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");
    private static volatile boolean debugLogging = false;

    private ActuatorDiagnostics() {}

    public static void setDebugLogging(boolean enabled) {
        debugLogging = enabled;
    }

    public static boolean isDebugLogging() {
        return debugLogging;
    }

    /**
     * Formats a single-line summary of the current actuation state.
     */
    public static String formatSummary(
            String botName,
            MovementIntent movement,
            RotationActuator rotation,
            int pendingActions) {

        return String.format("[Actuation:%s] move(fwd=%.2f, str=%.2f, sprint=%b, sneak=%b) rot(yaw=%.1f, pitch=%.1f -> target=%.1f, %.1f) actions=%d",
                botName,
                movement.forward(), movement.strafe(), movement.sprint(), movement.sneak(),
                rotation.getYaw(), rotation.getPitch(),
                rotation.getTargetYaw(), rotation.getTargetPitch(),
                pendingActions);
    }

    /**
     * Logs the actuation summary if debug logging is enabled.
     */
    public static void logIfDebug(
            String botName,
            MovementIntent movement,
            RotationActuator rotation,
            int pendingActions) {

        if (debugLogging) {
            LOGGER.info("{}", formatSummary(botName, movement, rotation, pendingActions));
        }
    }
}
