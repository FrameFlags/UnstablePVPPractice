package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EntityObservation;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.DistanceMath;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.RelativeGeometry;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;
import com.frameflags.unstablepvppractice.primebot.perception.tracking.EntityTracker;
import com.frameflags.unstablepvppractice.primebot.perception.tracking.TrackedEntity;

import java.util.*;

/**
 * Sensor responsible for discovering and sensing general entities in the world around PrimeBot.
 * Computes spatial, geometric, kinematic, and visibility parameters for each candidate entity.
 */
public final class EntitySensor {

    public static final double DEFAULT_SCAN_RADIUS = 32.0;

    private final double scanRadius;

    public EntitySensor() {
        this(DEFAULT_SCAN_RADIUS);
    }

    public EntitySensor(double scanRadius) {
        this.scanRadius = scanRadius;
    }

    /**
     * Senses nearby entities, updates tracking state, and produces immutable observations.
     */
    public Map<Integer, EntityObservation> sense(
            PrimeBotPlayerEntity bot,
            ServerWorld world,
            EntityTracker tracker,
            VisibilitySensor visibilitySensor,
            long currentTick) {

        if (bot == null || world == null) {
            return Collections.emptyMap();
        }

        ServerPlayerEntity botEntity = bot.getEntity();
        if (botEntity == null) {
            return Collections.emptyMap();
        }

        Vec3d botPos = new Vec3d(botEntity.getX(), botEntity.getY(), botEntity.getZ());
        Vec3d botEye = botEntity.getEyePos();
        Vec3d botVel = botEntity.getVelocity();
        float botYaw = botEntity.getYaw();
        float botPitch = botEntity.getPitch();

        Box searchBox = botEntity.getBoundingBox().expand(scanRadius);
        List<Entity> candidates = world.getOtherEntities(botEntity, searchBox, Entity::isAlive);

        Map<Integer, EntityObservation> observations = new LinkedHashMap<>();

        for (Entity target : candidates) {
            Vec3d targetPos = new Vec3d(target.getX(), target.getY(), target.getZ());
            Vec3d targetVel = target.getVelocity();
            Box targetBox = target.getBoundingBox();

            double dist = DistanceMath.distance3D(botPos, targetPos);
            double distSq = DistanceMath.squaredDistance3D(botPos, targetPos);
            double horizDist = DistanceMath.horizontalDistance(botPos, targetPos);
            double vertDist = DistanceMath.verticalDistance(botPos, targetPos);

            Vec3d relPos = RelativeGeometry.relativePosition(botPos, targetPos);
            double angleView = RelativeGeometry.angleFromView(botEye, botYaw, botPitch, targetPos);
            double closingVel = RelativeGeometry.closingVelocity(botPos, botVel, targetPos, targetVel);

            VisibilityStatus vis = visibilitySensor != null
                ? visibilitySensor.checkVisibility(world, bot, target, currentTick)
                : VisibilityStatus.VISIBLE;
            boolean losClear = (vis == VisibilityStatus.VISIBLE);

            String typeId = target.getType().getUntranslatedName();

            // Update tracker
            Vec3d estVel = targetVel;
            if (tracker != null) {
                TrackedEntity tracked = tracker.trackOrUpdate(
                    target.getId(),
                    target.getUuid(),
                    typeId,
                    targetPos,
                    targetVel,
                    currentTick,
                    vis
                );
                estVel = tracked.getAuthoritativeVelocity();
            }

            EntityObservation obs = new EntityObservation(
                target.getId(),
                target.getUuid(),
                typeId,
                targetPos,
                targetVel,
                estVel,
                targetBox,
                targetBox.getLengthX(),
                targetBox.getLengthY(),
                target.getStandingEyeHeight(),
                dist,
                horizDist,
                vertDist,
                distSq,
                relPos,
                angleView,
                closingVel,
                vis,
                losClear,
                target.isAlive(),
                currentTick
            );

            observations.put(target.getId(), obs);
        }

        return Map.copyOf(observations);
    }
}
