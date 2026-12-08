package com.frameflags.unstablepvppractice.primebot.perception.observation;

import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable snapshot of an observed projectile in flight.
 * Computes trajectory, intercept probability, and impact time relative to the bot.
 */
public record ProjectileObservation(
    EntityObservation base,
    String projectileType,
    @Nullable Integer ownerEntityId,
    Vec3d predictedDirection,
    @Nullable Vec3d predictedImpactPos,
    double etaTicks,
    boolean incomingTowardsBot,
    double threatSeverity
) {
    public ProjectileObservation {
        projectileType = projectileType == null ? "unknown" : projectileType;
        predictedDirection = predictedDirection == null ? Vec3d.ZERO : predictedDirection;
        threatSeverity = Math.max(0.0, Math.min(1.0, threatSeverity));
    }

    public int entityId() {
        return base.entityId();
    }

    public double distance() {
        return base.distance();
    }

    public boolean isImminentThreat() {
        return incomingTowardsBot && etaTicks >= 0 && etaTicks <= 15.0;
    }
}
