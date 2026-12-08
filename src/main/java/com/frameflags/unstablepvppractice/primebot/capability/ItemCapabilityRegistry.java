package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Ordered registry of capability providers.
 *
 * <p>Lookup copies the provider list, sorts by descending priority with
 * identifier-string tiebreaks, unions every supporting provider's grant, and
 * isolates provider failures so one broken provider cannot abort a scan.
 */
public final class ItemCapabilityRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private final Map<Identifier, ItemCapabilityProvider> providers = new LinkedHashMap<>();
    private final Set<Identifier> warnedProviders = Collections.synchronizedSet(new java.util.HashSet<>());

    /**
     * Registry with only the generic component/tag provider.
     */
    public static ItemCapabilityRegistry defaults() {
        ItemCapabilityRegistry registry = new ItemCapabilityRegistry();
        registry.register(new GenericComponentCapabilityProvider());
        return registry;
    }

    /**
     * Registers a provider. Duplicate identifiers are rejected.
     */
    public synchronized void register(ItemCapabilityProvider provider) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(provider.getId(), "provider id");
        if (providers.containsKey(provider.getId())) {
            throw new IllegalArgumentException("duplicate capability provider: " + provider.getId());
        }
        providers.put(provider.getId(), provider);
    }

    /**
     * Union of every supporting provider's capabilities for the stack.
     * Returns an unmodifiable set; never null.
     */
    public Set<ItemCapability> capabilities(ItemStack stack, ItemDescriptorContext context) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(context, "context");

        List<ItemCapabilityProvider> ordered;
        synchronized (this) {
            ordered = new ArrayList<>(providers.values());
        }
        ordered.sort(Comparator.comparingInt(ItemCapabilityProvider::getPriority).reversed()
                .thenComparing(provider -> provider.getId().toString()));

        EnumSet<ItemCapability> union = EnumSet.noneOf(ItemCapability.class);
        for (ItemCapabilityProvider provider : ordered) {
            try {
                if (!provider.supports(stack)) {
                    continue;
                }
                Set<ItemCapability> granted = provider.getCapabilities(stack, context);
                if (granted != null) {
                    union.addAll(granted);
                }
            } catch (Exception e) {
                if (warnedProviders.add(provider.getId())) {
                    LOGGER.warn("[PrimeBot] Capability provider {} failed; skipping: {}",
                            provider.getId(), e.toString());
                }
            }
        }
        return union.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(union));
    }
}
