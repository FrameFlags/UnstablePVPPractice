package com.frameflags.unstablepvppractice.primebot.perception.observation;

import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Immutable snapshot of the PrimeBot's own internal and kinematic state.
 * Captures physics, health, vitals, equipment, and status effects at a single tick.
 */
public record SelfObservation(
    Vec3d pos,
    Vec3d velocity,
    float yaw,
    float pitch,
    float headYaw,
    float health,
    float maxHealth,
    int foodLevel,
    float saturationLevel,
    int air,
    int maxAir,
    int armorValue,
    double armorToughness,
    boolean onGround,
    double fallDistance,
    boolean sprinting,
    boolean sneaking,
    boolean swimming,
    boolean gliding,
    boolean submergedInWater,
    boolean inLava,
    boolean onFire,
    int selectedHotbarSlot,
    ItemStack mainHandItem,
    ItemStack offHandItem,
    List<ItemStack> armorItems,
    Map<String, StatusEffectSnapshot> activeEffects,
    String focusTargetName
) {
    public SelfObservation {
        // Defensive copies for immutability
        mainHandItem = mainHandItem == null ? null : mainHandItem.copy();
        offHandItem = offHandItem == null ? null : offHandItem.copy();
        armorItems = armorItems == null ? List.of() : List.copyOf(armorItems.stream().filter(java.util.Objects::nonNull).map(ItemStack::copy).toList());
        activeEffects = activeEffects == null ? Collections.emptyMap() : Map.copyOf(activeEffects);
        focusTargetName = focusTargetName == null ? "" : focusTargetName;
    }

    /**
     * Immutable snapshot of an active status effect on the bot.
     */
    public record StatusEffectSnapshot(
        String effectId,
        int durationTicks,
        int amplifier,
        boolean ambient,
        boolean visible
    ) {}

    public boolean isAlive() {
        return health > 0.0f;
    }

    public boolean isLowHealth() {
        return health <= 6.0f; // <= 3 hearts
    }

    public boolean isCriticalHealth() {
        return health <= 4.0f; // <= 2 hearts
    }
}
