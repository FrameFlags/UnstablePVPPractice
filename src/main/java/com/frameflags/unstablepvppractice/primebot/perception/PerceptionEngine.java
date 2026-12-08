package com.frameflags.unstablepvppractice.primebot.perception;

import net.minecraft.server.world.ServerWorld;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.*;
import com.frameflags.unstablepvppractice.primebot.perception.sensor.*;
import com.frameflags.unstablepvppractice.primebot.perception.tracking.EntityTracker;

import java.util.*;

/**
 * Central orchestrator for PrimeBot's perception subsystem.
 *
 * <p>Coordinates sensors according to a tiered schedule, drives entity tracking and state estimation,
 * and publishes an immutable {@link WorldState} snapshot every tick.
 *
 * <p><b>Invariant:</b> This subsystem only observes, measures, filters, and reports state.
 * It contains zero decision-making, target selection, combat, or pathfinding logic.
 */
public final class PerceptionEngine {

    private final SelfSensor selfSensor;
    private final EntitySensor entitySensor;
    private final PlayerSensor playerSensor;
    private final ProjectileSensor projectileSensor;
    private final VisibilitySensor visibilitySensor;
    private final EnvironmentSensor environmentSensor;
    private final ThreatSensor threatSensor;
    private final EntityTracker entityTracker;
    private final PerceptionScheduler scheduler;

    private volatile WorldState lastWorldState;
    private long snapshotCounter = 0L;

    // Cache intermediate states across tiered ticks
    private Map<Integer, EntityObservation> cachedEntities = Collections.emptyMap();
    private Map<Integer, PlayerObservation> cachedPlayers = Collections.emptyMap();
    private EnvironmentObservation cachedEnv;
    private List<HazardObservation> cachedHazards = Collections.emptyList();

    // Diagnostics and metrics
    private long lastPerceptionTimeNanos = 0L;
    private long totalPerceptionTimeNanos = 0L;
    private long tickCount = 0L;

    public PerceptionEngine() {
        this(
            new SelfSensor(),
            new EntitySensor(),
            new PlayerSensor(),
            new ProjectileSensor(),
            new VisibilitySensor(),
            new EnvironmentSensor(),
            new ThreatSensor(),
            new EntityTracker(),
            new PerceptionScheduler()
        );
    }

    public PerceptionEngine(
            SelfSensor selfSensor,
            EntitySensor entitySensor,
            PlayerSensor playerSensor,
            ProjectileSensor projectileSensor,
            VisibilitySensor visibilitySensor,
            EnvironmentSensor environmentSensor,
            ThreatSensor threatSensor,
            EntityTracker entityTracker,
            PerceptionScheduler scheduler) {
        this.selfSensor = selfSensor;
        this.entitySensor = entitySensor;
        this.playerSensor = playerSensor;
        this.projectileSensor = projectileSensor;
        this.visibilitySensor = visibilitySensor;
        this.environmentSensor = environmentSensor;
        this.threatSensor = threatSensor;
        this.entityTracker = entityTracker;
        this.scheduler = scheduler;
        this.lastWorldState = WorldState.empty(0L);
    }

    /**
     * Executes the perception cycle for the current server tick.
     *
     * @param bot         the bot entity performing perception
     * @param world       the server world
     * @param currentTick the current server tick index
     * @return the published immutable {@link WorldState} snapshot
     */
    public WorldState tick(PrimeBotPlayerEntity bot, ServerWorld world, long currentTick) {
        long startTime = System.nanoTime();

        try {
            // Tier 3: Environmental survey & cache maintenance (every 5 ticks)
            if (scheduler.shouldRunTier3(currentTick) || cachedEnv == null) {
                EnvironmentSensor.EnvironmentSurvey envSurvey = environmentSensor.sense(bot, world);
                cachedEnv = envSurvey.observation();
                cachedHazards = envSurvey.hazards();
                entityTracker.purgeStale(currentTick, EntityTracker.DEFAULT_STALE_TICKS);
            }

            // Tier 2: Entity & player discovery, line-of-sight raycasts. Runs
            // every tick while a player is inside hot range; otherwise the
            // scheduler's 10 Hz cadence applies.
            if (scheduler.shouldRunTier2(currentTick, nearestPlayerDistanceSq(bot))
                    || cachedEntities.isEmpty()) {
                cachedEntities = entitySensor.sense(bot, world, entityTracker, visibilitySensor, currentTick);
                cachedPlayers = playerSensor.sense(bot, world, cachedEntities, entityTracker);
                visibilitySensor.purgeOldCache(currentTick);
            }

            // Tier 1: Self vitals, incoming projectiles, threat synthesis (every 1 tick)
            SelfObservation self = selfSensor.sense(bot);
            List<ProjectileObservation> projectiles = projectileSensor.sense(bot, world, cachedEntities, currentTick);
            List<ThreatObservation> threats = threatSensor.sense(self, projectiles, cachedPlayers, cachedHazards, cachedEnv, currentTick);

            snapshotCounter++;
            WorldState state = new WorldState(
                snapshotCounter,
                currentTick,
                System.currentTimeMillis(),
                self,
                cachedEntities,
                cachedPlayers,
                projectiles,
                cachedHazards,
                threats,
                cachedEnv
            );

            this.lastWorldState = state;
            return state;
        } finally {
            long duration = System.nanoTime() - startTime;
            lastPerceptionTimeNanos = duration;
            totalPerceptionTimeNanos += duration;
            tickCount++;
        }
    }

    /**
     * Squared distance to the closest cached player, or {@link Double#MAX_VALUE}
     * when the cache is empty. Compared against the squared hot-range radius so
     * the scheduler never needs a square root.
     */
    private double nearestPlayerDistanceSq(PrimeBotPlayerEntity bot) {
        double nearest = Double.MAX_VALUE;
        for (PlayerObservation player : cachedPlayers.values()) {
            nearest = Math.min(nearest, player.base().pos().squaredDistanceTo(bot.getEntity().getPos()));
        }
        return nearest;
    }

    public WorldState getWorldState() {
        return lastWorldState;
    }

    public EntityTracker getEntityTracker() {
        return entityTracker;
    }

    public VisibilitySensor getVisibilitySensor() {
        return visibilitySensor;
    }

    public PerceptionScheduler getScheduler() {
        return scheduler;
    }

    public long getLastPerceptionTimeNanos() {
        return lastPerceptionTimeNanos;
    }

    public double getAveragePerceptionTimeMicros() {
        if (tickCount == 0) return 0.0;
        return (totalPerceptionTimeNanos / (double) tickCount) / 1000.0;
    }

    public void clear() {
        entityTracker.clear();
        visibilitySensor.clear();
        cachedEntities = Collections.emptyMap();
        cachedPlayers = Collections.emptyMap();
        cachedEnv = null;
        cachedHazards = Collections.emptyList();
        lastWorldState = WorldState.empty(0L);
    }
}
