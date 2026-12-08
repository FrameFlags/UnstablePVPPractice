package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import com.frameflags.unstablepvppractice.primebot.perception.observation.*;

import java.util.*;

/**
 * Sensor responsible for synthesizing disparate sensor observations into a prioritized list
 * of deterministic threat conditions (projectiles, health alerts, environmental hazards, close hostiles).
 */
public final class ThreatSensor {

    public List<ThreatObservation> sense(
            SelfObservation self,
            List<ProjectileObservation> projectiles,
            Map<Integer, PlayerObservation> players,
            List<HazardObservation> hazards,
            EnvironmentObservation env,
            long currentTick) {

        List<ThreatObservation> threats = new ArrayList<>();

        // 1. Health threats
        if (self != null) {
            if (self.health() <= 4.0f) {
                threats.add(new ThreatObservation(
                    ThreatObservation.ThreatCategory.CRITICAL_HEALTH,
                    null,
                    1.0,
                    0.0,
                    "Health critically low: " + self.health() + " HP",
                    currentTick
                ));
            } else if (self.health() <= 8.0f) {
                threats.add(new ThreatObservation(
                    ThreatObservation.ThreatCategory.LOW_HEALTH,
                    null,
                    0.7,
                    0.0,
                    "Health low: " + self.health() + " HP",
                    currentTick
                ));
            }

            // Drowning threat
            if (self.submergedInWater() && self.air() < 60) {
                threats.add(new ThreatObservation(
                    ThreatObservation.ThreatCategory.DROWNING,
                    null,
                    0.85,
                    0.0,
                    "Oxygen depleting: air=" + self.air(),
                    currentTick
                ));
            }

            // Fall damage threat
            if (self.fallDistance() > 3.0f && !self.onGround()) {
                threats.add(new ThreatObservation(
                    ThreatObservation.ThreatCategory.FALL_DAMAGE,
                    null,
                    Math.min(1.0, self.fallDistance() / 15.0),
                    0.0,
                    "Falling: distance=" + self.fallDistance(),
                    currentTick
                ));
            }
        }

        // 2. Incoming projectiles
        if (projectiles != null) {
            for (ProjectileObservation proj : projectiles) {
                if (proj.incomingTowardsBot()) {
                    threats.add(new ThreatObservation(
                        ThreatObservation.ThreatCategory.PROJECTILE_INCOMING,
                        proj.entityId(),
                        proj.threatSeverity(),
                        proj.distance(),
                        "Incoming projectile (" + proj.projectileType() + ") ETA=" + String.format(Locale.ROOT, "%.1f", proj.etaTicks()) + "t",
                        currentTick
                    ));
                }
            }
        }

        // 3. Close hostiles / players
        if (players != null) {
            int closePlayerCount = 0;
            for (PlayerObservation player : players.values()) {
                if (player.distance() <= 4.5) {
                    closePlayerCount++;
                    double severity = Math.max(0.4, 1.0 - (player.distance() / 4.5));
                    threats.add(new ThreatObservation(
                        ThreatObservation.ThreatCategory.CLOSE_HOSTILE,
                        player.entityId(),
                        severity,
                        player.distance(),
                        "Close player: " + player.username() + " (" + String.format(Locale.ROOT, "%.1f", player.distance()) + "m)",
                        currentTick
                    ));
                }
            }
            if (closePlayerCount >= 2) {
                threats.add(new ThreatObservation(
                    ThreatObservation.ThreatCategory.OUTNUMBERED,
                    null,
                    Math.min(1.0, 0.4 + closePlayerCount * 0.2),
                    0.0,
                    "Outnumbered: " + closePlayerCount + " players nearby",
                    currentTick
                ));
            }
        }

        // 4. Hazards (Lava, Fire, TNT, Crystal)
        if (hazards != null) {
            for (HazardObservation hazard : hazards) {
                // A charged anchor clears a four-block radius, further than the
                // generic five-block gate; the survivor has to start running
                // before it is inside that radius.
                double range = hazard.type() == HazardObservation.HazardType.RESPAWN_ANCHOR_CHARGED
                        ? 7.0 : 5.0;
                if (hazard.distance() <= range) {
                    ThreatObservation.ThreatCategory cat = switch (hazard.type()) {
                        case TNT_PRIMED, END_CRYSTAL, EXPLOSIVE_PROJECTILE,
                             RESPAWN_ANCHOR_CHARGED -> ThreatObservation.ThreatCategory.EXPLOSION_IMMINENT;
                        default -> ThreatObservation.ThreatCategory.HAZARD_PROXIMITY;
                    };
                    threats.add(new ThreatObservation(
                        cat,
                        null,
                        hazard.severity(),
                        hazard.distance(),
                        hazard.description(),
                        currentTick
                    ));
                }
            }
        }

        // Sort threats descending by severity
        threats.sort(Comparator.comparingDouble(ThreatObservation::severity).reversed());

        return List.copyOf(threats);
    }
}
