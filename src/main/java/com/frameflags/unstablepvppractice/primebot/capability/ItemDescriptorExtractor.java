package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Optional;

/**
 * Normalizes live inventory stacks into immutable descriptors.
 *
 * <p>Reads standard data components, aggregated attributes, and enchantment
 * levels through mapped APIs only. Every derived field has a safe default;
 * a single malformed modifier degrades to zero for that field instead of
 * failing the scan. Never retains stacks, components, or inventories.
 */
public final class ItemDescriptorExtractor {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private final ItemCapabilityRegistry registry;

    public ItemDescriptorExtractor(ItemCapabilityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Extractor backed by the default component/tag registry.
     */
    public static ItemDescriptorExtractor defaults() {
        return new ItemDescriptorExtractor(ItemCapabilityRegistry.defaults());
    }

    /**
     * Empty-slot descriptor. Never touches registries.
     */
    public ItemDescriptor extractEmpty(InventorySlot slot) {
        return ItemDescriptor.empty(Objects.requireNonNull(slot, "slot"));
    }

    /**
     * Normalized snapshot of the stack in the given slot.
     */
    public ItemDescriptor extract(ItemStack stack, InventorySlot slot) {
        Objects.requireNonNull(slot, "slot");
        if (stack == null || stack.isEmpty()) {
            return ItemDescriptor.empty(slot);
        }

        ItemDescriptor.Builder builder = ItemDescriptor.builder(slot)
                .itemId(Registries.ITEM.getId(stack.getItem()))
                .count(stack.getCount())
                .damage(stack.getDamage())
                .maxDamage(stack.getMaxDamage());

        copyFood(stack, builder);
        copyConsumable(stack, builder);
        Optional<EquipmentSlot> equipmentSlot = copyEquippable(stack, builder);
        aggregateAttributes(stack, builder, equipmentSlot);
        copyEnchantments(stack, builder);

        ItemDescriptorContext context = new ItemDescriptorContext(slot, equipmentSlot);
        builder.capabilities(registry.capabilities(stack, context));

        return builder.build();
    }

    private static void copyFood(ItemStack stack, ItemDescriptor.Builder builder) {
        FoodComponent food = stack.get(DataComponentTypes.FOOD);
        if (food == null) {
            return;
        }
        builder.foodNutrition(food.nutrition())
                .foodSaturation(food.saturation())
                .alwaysEdible(food.canAlwaysEat());
    }

    private static void copyConsumable(ItemStack stack, ItemDescriptor.Builder builder) {
        // CONSUMABLE component does not exist in 1.21.1; use FOOD component instead
        // which is already handled above
    }

    private static Optional<EquipmentSlot> copyEquippable(ItemStack stack, ItemDescriptor.Builder builder) {
        // EQUIPPABLE component does not exist in 1.21.1; determine slot from item type
        return Optional.empty();
    }

    private static void aggregateAttributes(ItemStack stack, ItemDescriptor.Builder builder,
                                            Optional<EquipmentSlot> equipmentSlot) {
        AttributeModifiersComponent attributes = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (attributes == null) {
            return;
        }
        EquipmentSlot armorSlot = equipmentSlot.orElse(EquipmentSlot.MAINHAND);
        builder.attackDamage(aggregatedValue(attributes, EntityAttributes.GENERIC_ATTACK_DAMAGE, EquipmentSlot.MAINHAND));
        double attackSpeed =
                aggregatedValue(attributes, EntityAttributes.GENERIC_ATTACK_SPEED, EquipmentSlot.MAINHAND);
        builder.attackSpeed(attackSpeed);
        builder.cooldownTicks(attackSpeed > 0.0
                ? Math.max(1, (int) Math.floor(20.0 / attackSpeed))
                : 0);
        builder.armor(aggregatedValue(attributes, EntityAttributes.GENERIC_ARMOR, armorSlot));
        builder.armorToughness(aggregatedValue(attributes, EntityAttributes.GENERIC_ARMOR_TOUGHNESS, armorSlot));
        builder.entityReach(
                0.0);
    }

    /**
     * Item modifiers are deltas from the attribute's engine default, so the
     * base is read from the attribute itself rather than assumed.
     */
    private static double aggregatedValue(AttributeModifiersComponent attributes,
                                          net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.attribute.EntityAttribute> attribute,
                                          EquipmentSlot slot) {
        try {
            double base = attribute.value().getDefaultValue();
            return attributes.applyOperations(base, slot);
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Attribute aggregation failed, defaulting to 0: {}", e.toString());
            return 0.0;
        }
    }

    private static void copyEnchantments(ItemStack stack, ItemDescriptor.Builder builder) {
        ItemEnchantmentsComponent enchantments = stack.get(DataComponentTypes.ENCHANTMENTS);
        if (enchantments == null) {
            return;
        }
        try {
            builder.protectionLevel(levelOf(enchantments, Enchantments.PROTECTION))
                    .sharpnessLevel(levelOf(enchantments, Enchantments.SHARPNESS))
                    .mending(levelOf(enchantments, Enchantments.MENDING) > 0);
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Enchantment levels unreadable, defaulting to 0: {}", e.toString());
        }
    }

    private static int levelOf(ItemEnchantmentsComponent enchantments, RegistryKey<Enchantment> enchantment) {
        return enchantments.getEnchantments().stream()
                .filter(entry -> entry.getKey().map(enchantment::equals).orElse(false))
                .mapToInt(enchantments::getLevel)
                .max()
                .orElse(0);
    }
}
