package com.frameflags.unstablepvppractice.primebot.perception.observation;

import java.util.*;
import java.util.function.Predicate;

/**
 * Immutable master WorldState snapshot published by {@code PerceptionEngine} each perception tick.
 *
 * <p>Contains all observed entities, players, incoming projectiles, hazards, and synthesized threats,
 * along with the bot's own internal vitals.
 *
 * <p>Provides pure mathematical and positional queries without any strategic, tactical, or decision logic.
 */
public record WorldState(
    long snapshotId,
    long tick,
    long timestampMs,
    SelfObservation self,
    Map<Integer, EntityObservation> entities,
    Map<Integer, PlayerObservation> players,
    List<ProjectileObservation> projectiles,
    List<HazardObservation> hazards,
    List<ThreatObservation> threats,
    EnvironmentObservation environment
) {
    public WorldState {
        entities = entities == null ? Collections.emptyMap() : Map.copyOf(entities);
        players = players == null ? Collections.emptyMap() : Map.copyOf(players);
        projectiles = projectiles == null ? Collections.emptyList() : List.copyOf(projectiles);
        hazards = hazards == null ? Collections.emptyList() : List.copyOf(hazards);
        threats = threats == null ? Collections.emptyList() : List.copyOf(threats);
    }

    public static WorldState empty(long tick) {
        return new WorldState(
            0L,
            tick,
            System.currentTimeMillis(),
            new SelfObservation(
                null, null, 0f, 0f, 0f, 20f, 20f, 20, 5f, 300, 300, 0, 0.0,
                true, 0.0, false, false, false, false, false, false, false,
                0, null, null, null, null, ""
            ),
            Collections.emptyMap(),
            Collections.emptyMap(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            new EnvironmentObservation(null, null, null, null, null, null, true, false, false, false, false, 256.0, 15, 0, 0, 0, 0.0)
        );
    }

    public Optional<PlayerObservation> getNearestPlayer() {
        return players.values().stream()
            .min(Comparator.comparingDouble(PlayerObservation::distance));
    }

    public Optional<PlayerObservation> getNearestPlayer(Predicate<PlayerObservation> filter) {
        return players.values().stream()
            .filter(filter)
            .min(Comparator.comparingDouble(PlayerObservation::distance));
    }

    public Optional<EntityObservation> getNearestEntity() {
        return entities.values().stream()
            .min(Comparator.comparingDouble(EntityObservation::distance));
    }

    public List<PlayerObservation> getPlayersWithin(double radius) {
        double rSq = radius * radius;
        return players.values().stream()
            .filter(p -> p.squaredDistance() <= rSq)
            .sorted(Comparator.comparingDouble(PlayerObservation::squaredDistance))
            .toList();
    }

    public List<EntityObservation> getEntitiesWithin(double radius) {
        double rSq = radius * radius;
        return entities.values().stream()
            .filter(e -> e.squaredDistance() <= rSq)
            .sorted(Comparator.comparingDouble(EntityObservation::squaredDistance))
            .toList();
    }

    public List<PlayerObservation> getVisiblePlayers() {
        return players.values().stream()
            .filter(PlayerObservation::isVisible)
            .sorted(Comparator.comparingDouble(PlayerObservation::squaredDistance))
            .toList();
    }

    public Optional<ThreatObservation> getHighestThreat() {
        return threats.stream()
            .max(Comparator.comparingDouble(ThreatObservation::severity));
    }

    public boolean hasThreat(ThreatObservation.ThreatCategory category) {
        return threats.stream().anyMatch(t -> t.category() == category);
    }

    public boolean hasCriticalThreat() {
        return threats.stream().anyMatch(ThreatObservation::isCritical);
    }

    public boolean hasIncomingProjectiles() {
        return projectiles.stream().anyMatch(ProjectileObservation::incomingTowardsBot);
    }

    public int totalEntityCount() {
        return entities.size();
    }

    public int totalPlayerCount() {
        return players.size();
    }
}
