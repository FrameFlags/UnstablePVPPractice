package com.frameflags.unstablepvppractice.primebot.perception.observation;

import org.jetbrains.annotations.Nullable;

/**
 * Immutable snapshot of a synthesized threat condition.
 * Represents an immediate danger to PrimeBot identified during perception synthesis.
 */
public record ThreatObservation(
    ThreatCategory category,
    @Nullable Integer sourceEntityId,
    double severity,
    double distance,
    String description,
    long detectedTick
) {
    public enum ThreatCategory {
        PROJECTILE_INCOMING(0.8),
        CRITICAL_HEALTH(1.0),
        LOW_HEALTH(0.7),
        CLOSE_HOSTILE(0.6),
        EXPLOSION_IMMINENT(0.95),
        HAZARD_PROXIMITY(0.75),
        SUFFOCATION(0.9),
        DROWNING(0.85),
        FALL_DAMAGE(0.7),
        OUTNUMBERED(0.5);

        private final double defaultSeverity;

        ThreatCategory(double defaultSeverity) {
            this.defaultSeverity = defaultSeverity;
        }

        public double getDefaultSeverity() {
            return defaultSeverity;
        }
    }

    public ThreatObservation {
        category = category == null ? ThreatCategory.LOW_HEALTH : category;
        severity = Math.max(0.0, Math.min(1.0, severity));
        description = description == null ? category.name() : description;
    }

    public boolean isCritical() {
        return severity >= 0.85;
    }
}
