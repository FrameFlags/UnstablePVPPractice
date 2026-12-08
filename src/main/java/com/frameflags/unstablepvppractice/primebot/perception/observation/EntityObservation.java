package com.frameflags.unstablepvppractice.primebot.perception.observation;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.UUID;

/**
 * Immutable snapshot of any observed entity (player, mob, item, vehicle, etc.).
 * Contains kinematic, geometric, and visibility metrics computed relative to the bot.
 */
public record EntityObservation(
    int entityId,
    UUID uuid,
    String entityType,
    Vec3d pos,
    Vec3d rawVelocity,
    Vec3d estimatedVelocity,
    Box boundingBox,
    double width,
    double height,
    double eyeHeight,
    double distance,
    double horizontalDistance,
    double verticalDistance,
    double squaredDistance,
    Vec3d relativePos,
    double angleFromView,
    double closingVelocity,
    VisibilityStatus visibility,
    boolean lineOfSightClear,
    boolean alive,
    long lastSeenTick
) {
    public EntityObservation {
        // Defensive non-null fallbacks
        pos = pos == null ? Vec3d.ZERO : pos;
        rawVelocity = rawVelocity == null ? Vec3d.ZERO : rawVelocity;
        estimatedVelocity = estimatedVelocity == null ? rawVelocity : estimatedVelocity;
        boundingBox = boundingBox == null ? new Box(pos.x, pos.y, pos.z, pos.x, pos.y, pos.z) : boundingBox;
        relativePos = relativePos == null ? Vec3d.ZERO : relativePos;
        visibility = visibility == null ? VisibilityStatus.INVALID : visibility;
    }

    public boolean isVisible() {
        return visibility == VisibilityStatus.VISIBLE;
    }

    public boolean isClosingIn() {
        return closingVelocity > 0.05;
    }

    public boolean isMovingAway() {
        return closingVelocity < -0.05;
    }
}
