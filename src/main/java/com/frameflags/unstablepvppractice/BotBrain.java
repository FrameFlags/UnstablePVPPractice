package com.frameflags.unstablepvppractice;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pragmatic server-side bot combat controller for mob-based practice bots.
 * Not PrimeBot-parity, but far better than vanilla zombie AI: strafing, spacing,
 * jump-crits, periodic healing/buff simulation, and basic pearl/potion behavior.
 */
public final class BotBrain {
    private static final Map<UUID, BotState> STATES = new HashMap<>();

    private BotBrain() {
    }

    private static final class BotState {
        int strafeDir = 1;
        int strafeTicks = 0;
        int jumpCooldown = 0;
        int healCooldown = 0;
        int buffCooldown = 0;
        int pearlCooldown = 0;
        int potionCooldown = 0;
    }

    public static void tick(ServerWorld world) {
        // Find players and tagged soldiers in world; apply behavior.
        for (PlayerEntity player : world.getPlayers()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            Box area = player.getBoundingBox().expand(64.0);
            var soldiers = world.getEntitiesByClass(MobEntity.class, area,
                    e -> e.isAlive() && e.getCommandTags().contains(SoldierFactory.SOLDIER_TAG));
            for (MobEntity soldier : soldiers) {
                tickSoldier(world, soldier, player);
            }
        }
        // Clean stale states occasionally.
        if (world.getServer().getTicks() % 200 == 0) {
            STATES.entrySet().removeIf(e -> world.getEntity(e.getKey()) == null);
        }
    }

    private static void tickSoldier(ServerWorld world, MobEntity soldier, PlayerEntity target) {
        BotState st = STATES.computeIfAbsent(soldier.getUuid(), k -> new BotState());
        soldier.setTarget(target);

        double dx = target.getX() - soldier.getX();
        double dz = target.getZ() - soldier.getZ();
        double distSq = dx * dx + dz * dz;
        double dist = Math.sqrt(Math.max(1.0E-6, distSq));

        // Look at target.
        float yaw = (float) (MathHelper.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        soldier.setYaw(yaw);
        soldier.setHeadYaw(yaw);
        soldier.setBodyYaw(yaw);
        double dyEye = (target.getY() + target.getStandingEyeHeight() * 0.7) - (soldier.getY() + soldier.getStandingEyeHeight());
        float pitch = (float) -(MathHelper.atan2(dyEye, dist) * (180.0 / Math.PI));
        soldier.setPitch(MathHelper.clamp(pitch, -45f, 45f));

        // Strafe movement.
        if (--st.strafeTicks <= 0) {
            st.strafeTicks = 20 + soldier.getRandom().nextInt(30);
            st.strafeDir = soldier.getRandom().nextBoolean() ? 1 : -1;
        }
        double forward = 0.0;
        double strafe = 0.0;
        if (dist > 3.2) {
            forward = 1.0;
            strafe = st.strafeDir * 0.5;
        } else if (dist < 1.8) {
            forward = -0.6;
            strafe = st.strafeDir * 0.3;
        } else {
            forward = 0.2;
            strafe = st.strafeDir * 0.8;
        }

        // Sprint-like speed boost when chasing.
        double speed = dist > 6.0 ? 0.24 : 0.18;
        Vec3d move = new Vec3d(strafe, 0, forward);
        if (move.lengthSquared() > 1.0E-6) {
            move = move.normalize().multiply(speed);
            // Rotate by yaw to world coords.
            double rad = Math.toRadians(soldier.getYaw());
            double sin = MathHelper.sin((float) rad);
            double cos = MathHelper.cos((float) rad);
            double wx = move.x * cos - move.z * sin;
            double wz = move.z * cos + move.x * sin;
            Vec3d vel = soldier.getVelocity();
            soldier.setVelocity(wx, vel.y, wz);
            soldier.velocityDirty = true;
        }

        // Jump crit attempt when close and on ground.
        if (st.jumpCooldown > 0) st.jumpCooldown--;
        if (dist < 3.5 && soldier.isOnGround() && st.jumpCooldown <= 0 && soldier.getRandom().nextInt(6) == 0) {
            soldier.jump();
            st.jumpCooldown = 10;
        }

        // Basic attack swing when in range.
        if (dist < 3.2 && soldier.getRandom().nextInt(4) == 0) {
            soldier.swingHand(Hand.MAIN_HAND);
            soldier.tryAttack(target);
        }

        // Simulated healing/buffs (mobs can't drink potions reliably).
        if (st.healCooldown > 0) st.healCooldown--;
        if (soldier.getHealth() < soldier.getMaxHealth() * 0.55f && st.healCooldown <= 0) {
            soldier.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 2));
            soldier.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 40, 0));
            world.playSound(null, soldier.getX(), soldier.getY(), soldier.getZ(), SoundEvents.ENTITY_GENERIC_DRINK, SoundCategory.HOSTILE, 0.7f, 1.0f);
            st.healCooldown = 160;
        }
        if (st.buffCooldown > 0) st.buffCooldown--;
        if (st.buffCooldown <= 0) {
            soldier.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 120, 0));
            soldier.addStatusEffect(new StatusEffectInstance(StatusEffects.STRENGTH, 120, 0));
            st.buffCooldown = 400 + soldier.getRandom().nextInt(200);
        }

        // Simple pearl catch-up: throw ender pearl toward far target occasionally.
        if (st.pearlCooldown > 0) st.pearlCooldown--;
        if (dist > 14.0 && dist < 40.0 && st.pearlCooldown <= 0 && soldier.getRandom().nextInt(80) == 0) {
            EnderPearlEntity pearl = new EnderPearlEntity(world, soldier);
            Vec3d dir = target.getPos().add(0, target.getStandingEyeHeight() * 0.5, 0)
                    .subtract(soldier.getPos().add(0, soldier.getStandingEyeHeight(), 0)).normalize();
            pearl.setVelocity(dir.x, dir.y + 0.08, dir.z, 1.5f, 1.0f);
            world.spawnEntity(pearl);
            world.playSound(null, soldier.getX(), soldier.getY(), soldier.getZ(), SoundEvents.ENTITY_ENDER_PEARL_THROW, SoundCategory.HOSTILE, 1.0f, 1.0f);
            st.pearlCooldown = 200;
        }

        // Occasional self buff re-application window (mobs can't reliably use potions in 1.21.1 without NBT plumbing).
        if (st.potionCooldown > 0) st.potionCooldown--;
        if (dist < 10.0 && st.potionCooldown <= 0 && soldier.getRandom().nextInt(140) == 0) {
            soldier.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 200, 0));
            st.potionCooldown = 300;
        }
    }
}
