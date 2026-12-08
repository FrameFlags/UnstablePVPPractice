package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.block.CobwebBlock;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.TntBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.EnderPearlItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.MaceItem;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.WindChargeItem;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Identifier;

import java.util.EnumSet;
import java.util.Set;

/**
 * Default provider inferring capabilities from standard data components,
 * vanilla item tags, and mapped vanilla item/block behavior.
 *
 * <p>Never matches item names, display strings, or raw NBT. Anything that
 * cannot be proven from a component, tag, or mapped behavior is left for a
 * later behavior provider instead of guessed.
 */
public final class GenericComponentCapabilityProvider implements ItemCapabilityProvider {

    private static final Identifier ID = Identifier.of("primebot", "generic-components");

    @Override
    public Identifier getId() {
        return ID;
    }

    @Override
    public int getPriority() {
        return 0;
    }

    @Override
    public boolean supports(ItemStack stack) {
        return stack != null && !stack.isEmpty();
    }

    /**
     * The axe rule behind {@link ItemCapability#SHIELD_BREAK}: an item that
     * puts a raised shield on cooldown. Public so execution code can ask the
     * same question the capability scan answers.
     */
    public static boolean disablesShields(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (stack.isIn(ItemTags.AXES) || stack.getItem() instanceof AxeItem);
    }

    /**
     * The mace rule behind {@link ItemCapability#SMASH_ATTACK}: an item that
     * pays a falling smash bonus. Public so execution code can ask the same
     * question the capability scan answers.
     */
    public static boolean smashes(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (false
                    || stack.getItem() instanceof MaceItem);
    }

    @Override
    public Set<ItemCapability> getCapabilities(ItemStack stack, ItemDescriptorContext context) {
        EnumSet<ItemCapability> granted = EnumSet.noneOf(ItemCapability.class);
        if (stack == null || stack.isEmpty()) {
            return granted;
        }

        if (stack.contains(DataComponentTypes.FOOD)) {
            granted.add(ItemCapability.CONSUME_HEAL);
        } else if (false
                || stack.contains(DataComponentTypes.POTION_CONTENTS)) {
            granted.add(ItemCapability.CONSUME_BUFF);
        }

        // 1.21.1 has no blocks-attacks component yet: the shield item type is
        // the only evidence of a raisable guard (same style as the mace/bow
        // instanceof rules above).
        if (stack.getItem() instanceof ShieldItem) {
            granted.add(ItemCapability.DEFENSE_BLOCK);
        }

        // The component exists on custom items with an empty effect list; only
        // a non-empty list actually saves a life.
        // DEATH_PROTECTION component does not exist in 1.21.1; check for totem of undying
        if (stack.getItem() == net.minecraft.item.Items.TOTEM_OF_UNDYING) {
            granted.add(ItemCapability.DEATH_PROTECTION);
        }

        if (false
                || stack.isIn(ItemTags.SWORDS)
                || hasAttackDamage(stack)) {
            granted.add(ItemCapability.MELEE_STRIKE);
        }

        if (disablesShields(stack)) {
            granted.add(ItemCapability.MELEE_STRIKE);
            granted.add(ItemCapability.SHIELD_BREAK);
        }

        if (smashes(stack)) {
            granted.add(ItemCapability.SMASH_ATTACK);
        }

        if (stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem
                || stack.contains(DataComponentTypes.CHARGED_PROJECTILES)) {
            granted.add(ItemCapability.RANGED_PROJECTILE);
        }

        // A loaded crossbow carries its own projectile, so it counts as ammo
        // even when the inventory has no arrows left. The component exists on
        // every crossbow, empty until loaded, so presence is not enough.
        if (stack.isIn(ItemTags.ARROWS) || CrossbowItem.isCharged(stack)) {
            granted.add(ItemCapability.RANGED_AMMO);
        }

        if (stack.getItem() instanceof EnderPearlItem) {
            granted.add(ItemCapability.MOBILITY_TELEPORT);
        }

        if (stack.getItem() instanceof WindChargeItem) {
            granted.add(ItemCapability.MOBILITY_PROPEL);
        }

        if (stack.getItem() == Items.ELYTRA) {
            granted.add(ItemCapability.GLIDE);
        }

        if (stack.contains(DataComponentTypes.FIREWORKS)) {
            granted.add(ItemCapability.AERIAL_BOOST);
        }

        if (stack.getItem() == Items.WATER_BUCKET) {
            granted.add(ItemCapability.TERRAIN_CLUTCH);
        } else if (stack.getItem() == Items.LAVA_BUCKET) {
            granted.add(ItemCapability.AREA_DENIAL);
        }

        if (stack.getItem() instanceof BlockItem blockItem) {
            if (blockItem.getBlock() instanceof TntBlock
                    || blockItem.getBlock() instanceof RespawnAnchorBlock
                    || stack.getItem() instanceof net.minecraft.item.EndCrystalItem) {
                granted.add(ItemCapability.EXPLOSIVE_HAZARD);
            }
            if (blockItem.getBlock() instanceof CobwebBlock) {
                granted.add(ItemCapability.AREA_DENIAL);
            }
        } else if (stack.getItem() instanceof net.minecraft.item.EndCrystalItem) {
            granted.add(ItemCapability.EXPLOSIVE_HAZARD);
        }

        return granted;
    }

    private static boolean hasAttackDamage(ItemStack stack) {
        AttributeModifiersComponent attributes = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (attributes == null) {
            return false;
        }
        return attributes.modifiers().stream()
                .anyMatch(entry -> entry.attribute().equals(EntityAttributes.GENERIC_ATTACK_DAMAGE));
    }
}
