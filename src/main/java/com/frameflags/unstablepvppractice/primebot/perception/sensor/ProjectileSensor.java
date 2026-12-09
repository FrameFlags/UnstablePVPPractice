package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.thrown.ThrownEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EntityObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.ProjectileObservation;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.DistanceMath;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.RelativeGeometry;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.*;

/**
 * Sensor responsible for detecting projectiles in flight, computing trajectory lines,
 * estimating time-to-impact (ETA), and evaluating incoming intercept threat.
 */
public final class ProjectileSensor {

    public static final double DEFAULT_PROJECTILE_RADIUS = 32.0;
    public static final double COLLISION_RADIUS_THRESHOLD = 3.5; // Margin around bot hitbox for intercept detection

    private final double scanRadius;

    public ProjectileSensor() {
        this(DEFAULT_PROJECTILE_RADIUS);
    }

    public ProjectileSensor(double scanRadius) {
        this.scanRadius = scanRadius;
    }

    public List<ProjectileObservation> sense(
            PrimeBotPlayerEntity bot,
            ServerWorld world,
            Map<Integer, EntityObservation> entityObservations,
            long currentTick) {

        if (bot == null || world == null) {
            return Collections.emptyList();
        }

        ServerPlayerEntity botEntity = bot.getEntity();
        if (botEntity == null) {
            return Collections.emptyList();
        }

        Vec3d botCenter = botEntity.getBoundingBox().getCenter();
        Box scanBox = botEntity.getBoundingBox().expand(scanRadius);
        List<ProjectileEntity> projectiles = world.getEntitiesByClass(
            ProjectileEntity.class,
            scanBox,
            p -> p.isAlive() && !p.isOnGround()
        );

        List<ProjectileObservation> observations = new ArrayList<>();

        for (ProjectileEntity proj : projectiles) {
            // Ignore projectiles fired by the bot itself
            if (proj.getOwner() == botEntity) {
                continue;
            }

            Vec3d pPos = new Vec3d(proj.getX(), proj.getY(), proj.getZ());
            Vec3d pVel = proj.getVelocity();
            double speed = pVel.length();

            EntityObservation base = entityObservations != null ? entityObservations.get(proj.getId()) : null;
            if (base == null) {
                Box box = proj.getBoundingBox();
                double dist = DistanceMath.distance3D(botCenter, pPos);
                base = new EntityObservation(
                    proj.getId(),
                    proj.getUuid(),
                    proj.getType().getUntranslatedName(),
                    pPos,
                    pVel,
                    pVel,
                    box,
                    box.getLengthX(),
                    box.getLengthY(),
                    0.25,
                    dist,
                    DistanceMath.horizontalDistance(botCenter, pPos),
                    DistanceMath.verticalDistance(botCenter, pPos),
                    dist * dist,
                    RelativeGeometry.relativePosition(botCenter, pPos),
                    RelativeGeometry.angleFromView(botEntity.getEyePos(), botEntity.getYaw(), botEntity.getPitch(), pPos),
                    RelativeGeometry.closingVelocity(botCenter, botEntity.getVelocity(), pPos, pVel),
                    VisibilityStatus.VISIBLE,
                    true,
                    proj.isAlive(),
                    currentTick
                );
            }

            Integer ownerId = proj.getOwner() != null ? proj.getOwner().getId() : null;
            String typeName = proj.getType().getUntranslatedName();

            // Forward simulation instead of a straight-line CPA: arrows and
            // throwables fall, so the linear closest approach underestimates
            // the threat of a lobbed shot and overestimates a flat one. One
            // tick integrator, same constants as vanilla air physics.
            Approach approach = simulateApproach(botCenter, pPos, pVel, gravityOf(proj));

            ProjectileObservation obs = new ProjectileObservation(
                base,
                typeName,
                ownerId,
                speed > 1e-4 ? pVel.multiply(1.0 / speed) : Vec3d.ZERO,
                approach.impactPos(),
                approach.etaTicks(),
                approach.incoming(),
                approach.severity()
            );

            observations.add(obs);
        }

        return List.copyOf(observations);
    }

    /** One predicted intercept: closest approach over the next 40 ticks. */
    private record Approach(boolean incoming, double etaTicks, Vec3d impactPos, double severity) {
        static final Approach NONE = new Approach(false, -1.0, null, 0.0);
    }

    /** Vanilla air drag for projectiles (arrows and throwables both use 0.99). */
    private static final double AIR_DRAG = 0.99;
    /** Prediction horizon, two seconds. */
    private static final int HORIZON_TICKS = 40;

    /**
     * Vanilla-ish gravity per projectile family: persistent projectiles
     * (arrows, tridents) fall 0.05 per tick, throwables (pearls, potions,
     * snowballs, eggs) 0.03, and wind charges or fireworks fly straight.
     */
    private static double gravityOf(ProjectileEntity proj) {
        if (proj instanceof PersistentProjectileEntity) {
            return 0.05;
        }
        if (proj instanceof ThrownEntity) {
            return 0.03;
        }
        return 0.0;
    }

    /**
     * Integrates the projectile forward one tick at a time and returns the
     * closest approach to the bot centre. This is the same "simulate the
     * future path, then judge it" idea Meteor's ArrowDodge uses, implemented
     * here on our own physics constants.
     */
    private static Approach simulateApproach(Vec3d botCenter, Vec3d startPos,
                                             Vec3d startVel, double gravity) {
        if (startVel.lengthSquared() <= 1e-4) {
            return Approach.NONE;
        }
        Vec3d pos = startPos;
        Vec3d vel = startVel;
        double bestDistance = Double.MAX_VALUE;
        double bestTick = -1.0;
        Vec3d bestPos = null;
        for (int tick = 1; tick <= HORIZON_TICKS; tick++) {
            vel = vel.add(0.0, -gravity, 0.0).multiply(AIR_DRAG);
            pos = pos.add(vel);
            double distance = pos.distanceTo(botCenter);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestTick = tick;
                bestPos = pos;
            }
            if (pos.y < botCenter.y - 4.0) {
                break; // already past the bot vertically
            }
        }
        if (bestTick < 0.0 || bestPos == null || bestDistance > COLLISION_RADIUS_THRESHOLD) {
            return Approach.NONE;
        }
        double proxFactor = 1.0 - (bestDistance / COLLISION_RADIUS_THRESHOLD);
        double timeFactor = 1.0 - (bestTick / HORIZON_TICKS);
        double severity = Math.max(0.2, proxFactor * 0.6 + timeFactor * 0.4);
        return new Approach(true, bestTick, bestPos, severity);
    }
}
