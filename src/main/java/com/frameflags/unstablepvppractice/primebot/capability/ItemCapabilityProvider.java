package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;

import java.util.Set;

/**
 * Classification-only contract for generic item capabilities.
 *
 * <p>Providers never mutate stacks, plan actions, or inspect display names.
 * A provider that throws is skipped by the registry; classification continues.
 */
public interface ItemCapabilityProvider {

    /**
     * Stable registration identity.
     */
    Identifier getId();

    /**
     * Higher values run first. Ties break by identifier string.
     */
    int getPriority();

    /**
     * Whether this provider has anything to say about the stack.
     */
    boolean supports(ItemStack stack);

    /**
     * Capabilities provable for the stack in the given slot context.
     */
    Set<ItemCapability> getCapabilities(ItemStack stack, ItemDescriptorContext context);
}
