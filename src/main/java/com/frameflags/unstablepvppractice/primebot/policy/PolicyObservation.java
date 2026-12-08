package com.frameflags.unstablepvppractice.primebot.policy;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import com.frameflags.unstablepvppractice.primebot.capability.EnchantmentFingerprint;
import com.frameflags.unstablepvppractice.primebot.recording.EffectState;
import com.frameflags.unstablepvppractice.primebot.recording.OpponentState;
import com.frameflags.unstablepvppractice.primebot.recording.SelfState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the encoder's view of a live bot.
 *
 * <p>Semantics must stay identical to {@code RecordingService}: the policy was
 * trained on recorder rows, so a cheaper approximation here silently changes
 * the input distribution. Air ticks are tracked per player because server-side
 * players never accumulate vanilla {@code fallDistance}.
 */
public final class PolicyObservation {

    /** Matches the recorder range after the travel-target fix. */
    public static final double OPPONENT_RANGE = 128.0;

    private final Map<UUID, Integer> airTicks = new HashMap<>();

    public SelfState self(ServerPlayerEntity player) {
        Vec3d position = player.getPos();
        Vec3d velocity = player.getVelocity();
        List<String> hotbar = new ArrayList<>(SelfState.HOTBAR_SIZE);
        List<String> hotbarEnchantments = new ArrayList<>(SelfState.HOTBAR_SIZE);
        for (int slot = 0; slot < SelfState.HOTBAR_SIZE; slot++) {
            ItemStack stack = player.getInventory().getStack(slot);
            hotbar.add(itemId(stack));
            hotbarEnchantments.add(EnchantmentFingerprint.of(stack));
        }
        List<String> armor = List.of(
                itemId(player.getEquippedStack(EquipmentSlot.HEAD)),
                itemId(player.getEquippedStack(EquipmentSlot.CHEST)),
                itemId(player.getEquippedStack(EquipmentSlot.LEGS)),
                itemId(player.getEquippedStack(EquipmentSlot.FEET)));

        int ticks = player.isOnGround()
                ? 0
                : airTicks.getOrDefault(player.getUuid(), 0) + 1;
        airTicks.put(player.getUuid(), ticks);

        return new SelfState(
                player.getHealth(),
                player.getHungerManager().getFoodLevel(),
                position.x, position.y, position.z,
                velocity.x, velocity.y, velocity.z,
                player.getYaw(), player.getPitch(),
                player.isOnGround(), player.isSprinting(), player.isSneaking(),
                player.isUsingItem(), player.getItemUseTime(),
                player.handSwinging, player.checkFallFlying(),
                player.getAttackCooldownProgress(0.5f),
                itemId(player.getMainHandStack()),
                player.getInventory().selectedSlot,
                player.getAbsorptionAmount(),
                ticks,
                itemId(player.getOffHandStack()),
                hotbar, hotbarEnchantments, armor, effects(player));
    }

    public OpponentState opponent(ServerPlayerEntity player) {
        return opponent(player, nearest(player));
    }

    /**
     * Encodes an explicit target. The forced target outranks the nearest-entity
     * heuristic, so callers pass it in instead of letting a third player steal
     * the observation.
     */
    public OpponentState opponent(ServerPlayerEntity player, ServerPlayerEntity target) {
        if (target == null || target == player || target.isRemoved()
                || !target.isAlive() || target.isSpectator()) {
            return OpponentState.NONE;
        }
        Vec3d eye = player.getEyePos();
        Vec3d delta = target.getEyePos().subtract(eye);
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float targetYaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float targetPitch = horizontal < 1e-6
                ? (delta.y > 0 ? -90.0f : 90.0f)
                : (float) Math.toDegrees(-Math.atan2(delta.y, horizontal));
        Vec3d relativeVelocity = target.getVelocity().subtract(player.getVelocity());

        return new OpponentState(
                true,
                delta.x, delta.y, delta.z,
                relativeVelocity.x, relativeVelocity.y, relativeVelocity.z,
                delta.length(),
                MathHelper.wrapDegrees(targetYaw - player.getYaw()),
                targetPitch - player.getPitch(),
                target.getHealth(),
                itemId(target.getMainHandStack()),
                target.isBlocking(),
                target.isSprinting(),
                target.isOnGround(),
                itemId(target.getOffHandStack()),
                target.getAbsorptionAmount(),
                target.isUsingItem(),
                target.getItemUseTime(),
                target.timeUntilRegen,
                effects(target));
    }

    public static ServerPlayerEntity nearest(ServerPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        ServerPlayerEntity nearest = null;
        double bestSquared = OPPONENT_RANGE * OPPONENT_RANGE;
        for (ServerPlayerEntity other : (java.util.List<ServerPlayerEntity>) (java.util.List<?>) player.getEntityWorld().getPlayers()) {
            if (other == player || other.isRemoved() || !other.isAlive()
                    || other.isSpectator()) {
                continue;
            }
            double squared = eye.squaredDistanceTo(other.getEyePos());
            if (squared <= bestSquared) {
                bestSquared = squared;
                nearest = other;
            }
        }
        return nearest;
    }

    public void forget(UUID player) {
        airTicks.remove(player);
    }

    private static List<EffectState> effects(ServerPlayerEntity player) {
        List<EffectState> effects = new ArrayList<>();
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            effects.add(new EffectState(
                    effect.getEffectType().getIdAsString(),
                    effect.getAmplifier(),
                    effect.getDuration()));
        }
        effects.sort(Comparator.comparing(EffectState::id));
        return effects;
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty()
                ? "minecraft:air"
                : Registries.ITEM.getId(stack.getItem()).toString();
    }
}
