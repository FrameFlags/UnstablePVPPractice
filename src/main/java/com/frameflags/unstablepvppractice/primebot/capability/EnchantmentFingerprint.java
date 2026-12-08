package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact enchantment label for one stack, e.g. {@code minecraft:wind_burst:1}.
 *
 * <p>Two maces share the item id {@code minecraft:mace} and are still different
 * tactics, so the id alone cannot tell a Wind Burst swap from a Breach swap.
 * Sorted by id so one stack always writes the same string.
 *
 * <p>Dataset metadata only: no decision path may branch on it. The recorder and
 * {@code PolicyObservation} must agree, because the policy is trained on
 * recorder rows.
 */
public final class EnchantmentFingerprint {

    private EnchantmentFingerprint() {
    }

    public static String of(ItemStack stack) {
        ItemEnchantmentsComponent enchantments = stack.get(DataComponentTypes.ENCHANTMENTS);
        if (enchantments == null) return "";
        List<String> parts = new ArrayList<>();
        enchantments.getEnchantments().forEach(entry -> entry.getKey().ifPresent(key ->
                parts.add(key.getValue() + ":" + enchantments.getLevel(entry))));
        parts.sort(String::compareTo);
        return String.join(";", parts);
    }
}
