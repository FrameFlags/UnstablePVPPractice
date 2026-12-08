package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.projectile.ProjectileEntity;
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

            // Intercept trajectory calculation (Closest Point of Approach)
            Vec3d r = pPos.subtract(botCenter);
            double velSq = pVel.lengthSquared();

            boolean incoming = false;
            double etaTicks = -1.0;
            Vec3d predictedImpact = null;
            double threatSeverity = 0.0;

            if (velSq > 1e-4) {
                // t_cpa = - (r . v) / (v . v) where r = pPos - botCenter
                double tCpa = -r.dotProduct(pVel) / velSq;

                if (tCpa > 0.0 && tCpa <= 40.0) { // Will reach CPA in next 2 seconds
                    Vec3d cpaPos = pPos.add(pVel.multiply(tCpa));
                    double cpaDistance = cpaPos.distanceTo(botCenter);

                    if (cpaDistance <= COLLISION_RADIUS_THRESHOLD) {
                        incoming = true;
                        etaTicks = tCpa;
                        predictedImpact = cpaPos;

                        double proxFactor = 1.0 - (cpaDistance / COLLISION_RADIUS_THRESHOLD);
                        double timeFactor = 1.0 - (tCpa / 40.0);
                        threatSeverity = Math.max(0.2, proxFactor * 0.6 + timeFactor * 0.4);
                    }
                }
            }

            ProjectileObservation obs = new ProjectileObservation(
                base,
                typeName,
                ownerId,
                speed > 1e-4 ? pVel.multiply(1.0 / speed) : Vec3d.ZERO,
                predictedImpact,
                etaTicks,
                incoming,
                threatSeverity
            );

            observations.add(obs);
        }

        return List.copyOf(observations);
    }
}
