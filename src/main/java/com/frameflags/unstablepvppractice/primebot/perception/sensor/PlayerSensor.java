package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EntityObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.DistanceMath;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.RelativeGeometry;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;
import com.frameflags.unstablepvppractice.primebot.perception.tracking.EntityTracker;

import java.util.*;

/**
 * Sensor specializing in observing player entities (both human players and other bots).
 * Extracts equipment, health, team affiliation, combat stances (blocking/using items), and latency.
 */
public final class PlayerSensor {

    /**
     * How far away an already-known player is still worth chasing.
     *
     * <p>{@link EntitySensor} scans 32 blocks for general entities and pays a
     * visibility raycast per candidate. Players are the one entity type worth
     * tracking past that: a fleeing opponent at 40 blocks is exactly the case
     * the bot used to forget about.
     *
     * <p>The far path is a <b>persistence</b> band, not an acquisition one.
     * A player outside the entity scan is only synthesized when the tracker
     * already holds it — i.e. the bot has actually seen that player before.
     * Without that gate a bot would acquire brand-new targets through walls,
     * which is both unhuman and (in the shared GameTest world) let one test's
     * arena target another's.
     *
     * <p>There is no distance cap. A player who runs is still in
     * {@code world.getPlayers()} and still observable; dropping the track at a
     * fixed radius is exactly the "bot forgets the fight" failure Phase 22
     * started to fix and this phase finishes. The track ends when the player
     * leaves the world or the tracker purges it, not when the gap grows.
     */
    public Map<Integer, PlayerObservation> sense(
            PrimeBotPlayerEntity bot,
            ServerWorld world,
            Map<Integer, EntityObservation> entityObservations,
            EntityTracker tracker) {

        if (bot == null || world == null) {
            return Collections.emptyMap();
        }

        ServerPlayerEntity botEntity = bot.getEntity();
        if (botEntity == null) {
            return Collections.emptyMap();
        }

        Map<Integer, PlayerObservation> playerObservations = new LinkedHashMap<>();
        String focusTargetName = bot.getFocusTargetName();

        for (PlayerEntity player : world.getPlayers()) {
            // Spectators are not part of the fight in any gamemode: they are
            // invisible to every other player and cannot be hit. Sensing one
            // used to make the bot chase and swing at a ghost.
            if (player == botEntity || !player.isAlive() || player.isSpectator()) {
                continue;
            }

            String username = player.getGameProfile() != null ? player.getName().getString() : "Unknown";
            boolean forcedTarget = focusTargetName != null
                    && !focusTargetName.isEmpty()
                    && focusTargetName.equals(username);

            EntityObservation base = entityObservations != null ? entityObservations.get(player.getId()) : null;
            if (base == null) {
                // Outside the general entity scan. Only a player this bot has
                // already acquired survives here: the chase band extends a
                // known target, it never conjures a new one through a wall.
                // The operator's forced target is the one exception: the
                // command names it explicitly, so it must be acquired even
                // before the bot has seen it, or a distant target silently
                // loses to the nearest player.
                if (!forcedTarget && (tracker == null || !tracker.isTracked(player.getId()))) {
                    continue;
                }
                base = observeFar(botEntity, player, world.getTime());
                if (base == null) {
                    continue;
                }
                // Refresh the track so the 40-tick stale purge does not drop
                // a target that is merely running: a sprinting player clears
                // the 32-block scan in under two seconds.
                if (tracker != null) {
                    tracker.trackOrUpdate(
                            player.getId(),
                            player.getUuid(),
                            player.getType().getUntranslatedName(),
                            player.getPos(),
                            player.getVelocity(),
                            world.getTime(),
                            VisibilityStatus.OUT_OF_RANGE);
                }
            }
            ItemStack mainHand = player.getMainHandStack();
            ItemStack offHand = player.getOffHandStack();
            List<ItemStack> armor = List.of(
                player.getEquippedStack(EquipmentSlot.HEAD),
                player.getEquippedStack(EquipmentSlot.CHEST),
                player.getEquippedStack(EquipmentSlot.LEGS),
                player.getEquippedStack(EquipmentSlot.FEET)
            );

            double toughness = 0.0;
            try {
                var attr = player.getAttributeInstance(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
                if (attr != null) toughness = attr.getValue();
            } catch (Throwable ignored) {}

            int ping = 0;
            if (player instanceof ServerPlayerEntity spe && spe.networkHandler != null) {
                ping = spe.networkHandler.getLatency();
            }

            String teamName = "";
            if (player.getScoreboardTeam() != null) {
                teamName = player.getScoreboardTeam().getName();
            }

            PlayerObservation obs = new PlayerObservation(
                base,
                username,
                player.getHealth(),
                player.getMaxHealth(),
                player.getHungerManager() != null ? player.getHungerManager().getFoodLevel() : 20,
                player.getArmor(),
                toughness,
                mainHand,
                offHand,
                armor,
                player.isSneaking(),
                player.isSprinting(),
                player.isBlocking(),
                player.isUsingItem(),
                ping,
                teamName,
                player.isCreative()
            );

            playerObservations.put(player.getId(), obs);
        }

        return Map.copyOf(playerObservations);
    }

    /**
     * Builds the same geometry {@link EntitySensor} would, minus tracking and
     * line of sight, for a player outside the entity scan.
     */
    private static EntityObservation observeFar(ServerPlayerEntity botEntity,
                                                PlayerEntity player,
                                                long tick) {
        Vec3d botPos = botEntity.getPos();
        Vec3d targetPos = player.getPos();
        double distance = DistanceMath.distance3D(botPos, targetPos);

        Vec3d targetVel = player.getVelocity();
        Box box = player.getBoundingBox();
        return new EntityObservation(
            player.getId(),
            player.getUuid(),
            player.getType().getUntranslatedName(),
            targetPos,
            targetVel,
            targetVel,
            box,
            box.getLengthX(),
            box.getLengthY(),
            player.getStandingEyeHeight(),
            distance,
            DistanceMath.horizontalDistance(botPos, targetPos),
            DistanceMath.verticalDistance(botPos, targetPos),
            distance * distance,
            RelativeGeometry.relativePosition(botPos, targetPos),
            RelativeGeometry.angleFromView(
                botEntity.getEyePos(), botEntity.getYaw(), botEntity.getPitch(), targetPos),
            RelativeGeometry.closingVelocity(
                botPos, botEntity.getVelocity(), targetPos, targetVel),
            VisibilityStatus.OUT_OF_RANGE,
            false,
            player.isAlive(),
            tick);
    }
}
