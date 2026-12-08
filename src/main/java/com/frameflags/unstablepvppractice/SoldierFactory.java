package com.frameflags.unstablepvppractice;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.WitherSkeletonEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/** Builds vanilla-mob soldiers and applies the selected player kit. */
public final class SoldierFactory {
    public static final String SOLDIER_TAG = "usp_soldier";

    private SoldierFactory() {
    }

    public static void applyKit(ServerPlayerEntity player, KitDefinition kit) {
        KitApplier.apply(player, kit);
    }



    public static MobEntity spawnSoldier(ServerWorld world, String kind, double x, double y, double z, FightType fightType) {
        MobEntity soldier = spawnSoldierBase(world, kind, x, y, z);
        applyBotLoadout(soldier, kind, fightType);
        finalizeSoldier(world, soldier, kind);
        return soldier;
    }

    public static MobEntity spawnSoldier(ServerWorld world, String kind, double x, double y, double z) {
        MobEntity soldier = spawnSoldierBase(world, kind, x, y, z);
        applyBotLoadout(soldier, kind, FightType.NETH_POT);
        finalizeSoldier(world, soldier, kind);
        return soldier;
    }

    private static MobEntity spawnSoldierBase(ServerWorld world, String kind, double x, double y, double z) {
        boolean nullSoldier = "null".equals(kind);
        MobEntity soldier = nullSoldier ? new WitherSkeletonEntity(EntityType.WITHER_SKELETON, world) : new ZombieEntity(world);
        soldier.setPos(x, y, z);
        String label = nullSoldier ? "NULL" : "elite".equals(kind) ? "High-Ranked LAW Soldier" : "LAW Soldier";
        soldier.setCustomName(Text.literal(label));
        soldier.setCustomNameVisible(true);
        soldier.setPersistent();
        if (soldier instanceof ZombieEntity zombie) {
            zombie.setCanPickUpLoot(false);
        }
        return soldier;
    }

    private static void finalizeSoldier(ServerWorld world, MobEntity soldier, String kind) {
        boolean elite = "elite".equals(kind);
        boolean nullSoldier = "null".equals(kind);
        setBase(soldier, EntityAttributes.GENERIC_MAX_HEALTH, nullSoldier ? 120.0 : elite ? 60.0 : 30.0);
        setBase(soldier, EntityAttributes.GENERIC_ATTACK_DAMAGE, nullSoldier ? 12.0 : elite ? 7.0 : 4.0);
        setBase(soldier, EntityAttributes.GENERIC_MOVEMENT_SPEED, nullSoldier ? 0.14 : elite ? 0.12 : 0.10);
        soldier.setHealth(soldier.getMaxHealth());
        soldier.addCommandTag(SOLDIER_TAG);
        world.spawnEntity(soldier);
    }

    private static void applyBotLoadout(MobEntity soldier, String kind, FightType fightType) {
        MapProfile profile = MapProfile.forType(fightType);
        String kitId = switch (kind) {
            case "elite" -> profile.botKitId();
            case "null" -> "mace";
            default -> profile.defaultKitId() != null ? profile.defaultKitId() : profile.botKitId();
        };
        KitDefinition kit = PracticeContent.kit(kitId);
        if (kit == null) {
            // fallback by practice
            kit = PracticeContent.kit(profile.botKitId());
        }
        if (kit != null) {
            KitApplier.applyToMob(soldier, kit);
            return;
        }

        // Fallback to simple gear if kits unavailable.
        Registry<net.minecraft.enchantment.Enchantment> enchantments =
                soldier.getWorld().getRegistryManager().get(RegistryKeys.ENCHANTMENT);
        boolean elite = "elite".equals(kind);
        boolean nullSoldier = "null".equals(kind);
        String weapon = nullSoldier ? "minecraft:netherite_sword" : elite ? "minecraft:diamond_sword" : "minecraft:iron_sword";
        int weaponLevel = nullSoldier ? 5 : elite ? 3 : 1;
        soldier.equipStack(EquipmentSlot.MAINHAND,
                enchanted(soldier.getWorld(), enchantments, weapon, "minecraft:sharpness", weaponLevel));
        String chest = nullSoldier ? "minecraft:netherite_chestplate" : elite ? "minecraft:diamond_chestplate" : "minecraft:iron_chestplate";
        String helmet = nullSoldier ? "minecraft:netherite_helmet" : elite ? "minecraft:diamond_helmet" : "minecraft:iron_helmet";
        soldier.equipStack(EquipmentSlot.CHEST,
                enchanted(soldier.getWorld(), enchantments, chest, "minecraft:protection", nullSoldier ? 4 : elite ? 2 : 1));
        soldier.equipStack(EquipmentSlot.HEAD,
                enchanted(soldier.getWorld(), enchantments, helmet, "minecraft:protection", nullSoldier ? 4 : elite ? 2 : 1));
    }

    private static ItemStack enchanted(World world, Registry<net.minecraft.enchantment.Enchantment> enchantments,
                                       String itemId, String enchantId, int level) {
        Identifier id = Identifier.tryParse(itemId);
        Identifier enchantKey = Identifier.tryParse(enchantId);
        Item item = id == null ? null : Registries.ITEM.get(id);
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item);
        if (enchantKey != null) {
            RegistryEntry<net.minecraft.enchantment.Enchantment> enchantment =
                    enchantments.getEntry(enchantKey).orElse(null);
            if (enchantment != null) {
                stack.addEnchantment(enchantment, level);
            }
        }
        return stack;
    }

    private static void setBase(net.minecraft.entity.LivingEntity entity,
                                RegistryEntry<EntityAttribute> attribute, double value) {
        var instance = entity.getAttributeInstance(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private static EquipmentSlot slotFor(String itemId) {
        if (itemId.contains("helmet")) return EquipmentSlot.HEAD;
        if (itemId.contains("chestplate")) return EquipmentSlot.CHEST;
        if (itemId.contains("leggings")) return EquipmentSlot.LEGS;
        if (itemId.contains("boots")) return EquipmentSlot.FEET;
        if (itemId.contains("sword") || itemId.contains("axe") || itemId.contains("bow")) return EquipmentSlot.MAINHAND;
        if (itemId.contains("shield")) return EquipmentSlot.OFFHAND;
        return null;
    }
}
