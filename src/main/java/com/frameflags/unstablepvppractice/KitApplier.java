package com.frameflags.unstablepvppractice;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryOps;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/** Applies a KitDefinition to a player or mob. Uses ItemStack.CODEC with RegistryOps so components resolve in 1.21.1. */
public final class KitApplier {
    private static final Logger LOGGER = LoggerFactory.getLogger("unstablepvppractice");

    private KitApplier() {
    }

    public static void apply(ServerPlayerEntity player, KitDefinition kit) {
        if (player == null || kit == null) return;
        PlayerInventory inventory = player.getInventory();
        inventory.clear();

        RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, player.getEntityWorld().getRegistryManager());

        for (KitEntry entry : kit.entries()) {
            ItemStack stack = decodeStack(ops, kit, entry);
            if (stack.isEmpty()) continue;
            inventory.setStack(entry.slot().inventoryIndex(), stack);
        }

        inventory.selectedSlot = Math.max(0, Math.min(8, kit.selectedHotbar()));
        player.currentScreenHandler.sendContentUpdates();
        applyBonuses(player, kit);
    }

    /** Apply kit to a mob: armor/offhand + selected hotbar item as mainhand. */
    public static void applyToMob(MobEntity mob, KitDefinition kit) {
        if (mob == null || kit == null) return;
        RegistryOps<JsonElement> ops = RegistryOps.of(JsonOps.INSTANCE, mob.getEntityWorld().getRegistryManager());

        ItemStack selected = ItemStack.EMPTY;
        for (KitEntry entry : kit.entries()) {
            ItemStack stack = decodeStack(ops, kit, entry);
            if (stack.isEmpty()) continue;
            int idx = entry.slot().inventoryIndex();
            EquipmentSlot slot = equipmentSlotForIndex(idx);
            if (slot != null) {
                mob.equipStack(slot, stack);
                if (slot.getType() == EquipmentSlot.Type.HAND) {
                    mob.setEquipmentDropChance(slot, 0.0f);
                } else {
                    mob.setEquipmentDropChance(slot, 0.0f);
                }
            }
            if (idx == kit.selectedHotbar()) {
                selected = stack.copy();
            }
        }
        if (!selected.isEmpty()) {
            mob.equipStack(EquipmentSlot.MAINHAND, selected);
            mob.setEquipmentDropChance(EquipmentSlot.MAINHAND, 0.0f);
        }
        applyBonuses(mob, kit);
    }

    private static ItemStack decodeStack(RegistryOps<JsonElement> ops, KitDefinition kit, KitEntry entry) {
        String itemId = entry.itemId();
        Identifier identifier = Identifier.tryParse(itemId);
        if (identifier == null || !Registries.ITEM.containsId(identifier)) {
            LOGGER.warn("[USP] kit '{}' skipped unknown item '{}'", kit.id(), itemId);
            return ItemStack.EMPTY;
        }

        Item item = Registries.ITEM.get(identifier);
        int count = Math.min(entry.count(), new ItemStack(item).getMaxCount());

        JsonObject encoded = new JsonObject();
        encoded.addProperty("id", itemId);
        encoded.addProperty("count", count);
        if (entry.hasComponents()) {
            encoded.add("components", entry.components());
        }

        DataResult<ItemStack> decoded = ItemStack.CODEC.parse(ops, encoded);
        Optional<ItemStack> parsed = decoded.result();
        if (parsed.isEmpty() || parsed.get().isEmpty()) {
            LOGGER.warn("[USP] kit '{}' item '{}' in {} rejected: {}", kit.id(), itemId, entry.slot().token(),
                    decoded.error().map(DataResult.Error::message).orElse("unknown error"));
            return ItemStack.EMPTY;
        }

        ItemStack stack = parsed.get();
        stack.setCount(count);
        return stack;
    }

    private static EquipmentSlot equipmentSlotForIndex(int inventoryIndex) {
        return switch (inventoryIndex) {
            case 36 -> EquipmentSlot.FEET;
            case 37 -> EquipmentSlot.LEGS;
            case 38 -> EquipmentSlot.CHEST;
            case 39 -> EquipmentSlot.HEAD;
            case 40 -> EquipmentSlot.OFFHAND;
            default -> null;
        };
    }

    private static void applyBonuses(LivingEntity entity, KitDefinition kit) {
        setBase(entity, EntityAttributes.GENERIC_MAX_HEALTH, 20.0 + kit.healthBonus());
        entity.setHealth(entity.getMaxHealth());
        setBase(entity, EntityAttributes.GENERIC_ATTACK_DAMAGE, 1.0 + kit.damageBonus());
        setBase(entity, EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.1 + kit.speedBonus());
    }

    private static void setBase(LivingEntity entity, RegistryEntry<EntityAttribute> attribute, double value) {
        var instance = entity.getAttributeInstance(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }
}
