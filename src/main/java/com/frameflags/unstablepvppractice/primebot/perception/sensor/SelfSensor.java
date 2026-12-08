package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.SelfObservation;

import java.util.*;

/**
 * Sensor responsible for reading and capturing PrimeBot's internal, kinematic, vitals, and equipment state.
 */
public final class SelfSensor {

    public SelfObservation sense(PrimeBotPlayerEntity bot) {
        if (bot == null) {
            return empty();
        }

        ServerPlayerEntity entity = bot.getEntity();
        if (entity == null) {
            return empty();
        }

        // Equipment items
        ItemStack mainHand = entity.getMainHandStack();
        ItemStack offHand = entity.getOffHandStack();
        List<ItemStack> armor = List.of(
            entity.getEquippedStack(EquipmentSlot.HEAD),
            entity.getEquippedStack(EquipmentSlot.CHEST),
            entity.getEquippedStack(EquipmentSlot.LEGS),
            entity.getEquippedStack(EquipmentSlot.FEET)
        );

        // Status effects
        Map<String, SelfObservation.StatusEffectSnapshot> effects = new HashMap<>();
        for (StatusEffectInstance inst : entity.getStatusEffects()) {
            String effectId = inst.getEffectType().getIdAsString();
            effects.put(effectId, new SelfObservation.StatusEffectSnapshot(
                effectId,
                inst.getDuration(),
                inst.getAmplifier(),
                inst.isAmbient(),
                inst.shouldShowParticles()
            ));
        }

        double toughness = 0.0;
        try {
            var attr = entity.getAttributeInstance(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
            if (attr != null) toughness = attr.getValue();
        } catch (Throwable ignored) {}

        return new SelfObservation(
            new Vec3d(entity.getX(), entity.getY(), entity.getZ()),
            entity.getVelocity(),
            entity.getYaw(),
            entity.getPitch(),
            entity.getHeadYaw(),
            entity.getHealth(),
            entity.getMaxHealth(),
            entity.getHungerManager() != null ? entity.getHungerManager().getFoodLevel() : 20,
            entity.getHungerManager() != null ? entity.getHungerManager().getSaturationLevel() : 5f,
            entity.getAir(),
            entity.getMaxAir(),
            entity.getArmor(),
            toughness,
            entity.isOnGround(),
            entity.fallDistance,
            entity.isSprinting(),
            entity.isSneaking(),
            entity.isSwimming(),
            entity.checkFallFlying(),
            entity.isSubmergedInWater(),
            entity.isInLava(),
            entity.isOnFire(),
            entity.getInventory() != null ? entity.getInventory().selectedSlot : 0,
            mainHand,
            offHand,
            armor,
            effects,
            bot.getFocusTargetName()
        );
    }

    private static SelfObservation empty() {
        return new SelfObservation(
            null, null, 0f, 0f, 0f, 0f, 20f, 20, 5f, 300, 300, 0, 0.0,
            false, 0.0, false, false, false, false, false, false, false,
            0, ItemStack.EMPTY, ItemStack.EMPTY, List.of(), Collections.emptyMap(), ""
        );
    }
}
