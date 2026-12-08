package com.frameflags.unstablepvppractice.primebot.perception.observation;

import net.minecraft.util.math.Vec3d;

/**
 * Immutable snapshot of an observed environmental or explosive hazard.
 */
public record HazardObservation(
    HazardType type,
    Vec3d pos,
    double distance,
    double severity,
    String description
) {
    public enum HazardType {
        LAVA(0.9),
        FIRE(0.5),
        VOID(1.0),
        FALL_HAZARD(0.7),
        TNT_PRIMED(0.95),
        END_CRYSTAL(0.95),
        RESPAWN_ANCHOR_CHARGED(0.95),
        EXPLOSIVE_PROJECTILE(0.85),
        WITHER_ROSE(0.6),
        POWDER_SNOW(0.5);

        private final double defaultSeverity;

        HazardType(double defaultSeverity) {
            this.defaultSeverity = defaultSeverity;
        }

        public double getDefaultSeverity() {
            return defaultSeverity;
        }
    }

    public HazardObservation {
        type = type == null ? HazardType.FIRE : type;
        pos = pos == null ? Vec3d.ZERO : pos;
        severity = Math.max(0.0, Math.min(1.0, severity));
        description = description == null ? type.name() : description;
    }

    public boolean isCritical() {
        return severity >= 0.8 && distance < 4.0;
    }
}
