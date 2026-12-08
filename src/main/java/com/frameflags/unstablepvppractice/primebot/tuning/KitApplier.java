package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryOps;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

/**
 * Resolves a validated {@link KitDefinition} against the live item registry and
 * writes it into a spawned player's inventory.
 *
 * <p>This is the only place a kit touches the game. Combat and decision code
 * never see kit ids: they read the resulting inventory through the existing
 * capability snapshot, so a kit is just a different starting loadout.
 *
 * <p>Unknown items and item components that fail vanilla validation are skipped
 * with a warning instead of failing the spawn. That keeps a world loadable after
 * a mod or datapack removes an item, while the parser still rejects malformed
 * ids before they reach this point.
 */
public final class KitApplier {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private KitApplier() {}

    public static void apply(ServerPlayerEntity player, KitDefinition kit) {
        if (player == null || kit == null) {
            return;
        }

        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        // Enchantments live in a dynamic registry, so JsonOps alone cannot
        // resolve them: the codec would drop the component and hand back a
        // partial stack. RegistryOps is what makes the enchantment survive.
        RegistryOps<JsonElement> ops = RegistryOps.of(
                JsonOps.INSTANCE, player.getEntityWorld().getRegistryManager());
        for (KitEntry entry : kit.entries()) {
            String itemId = entry.itemId();
            Identifier identifier = Identifier.tryParse(itemId);
            if (identifier == null || !Registries.ITEM.containsId(identifier)) {
                LOGGER.warn("[PrimeBot] kit '{}' skipped unknown item '{}'", kit.id(), itemId);
                continue;
            }

            Item item = Registries.ITEM.get(identifier);
            int count = Math.min(entry.count(), new ItemStack(item).getMaxCount());

            JsonObject encoded = new JsonObject();
            encoded.addProperty("id", itemId);
            encoded.addProperty("count", count);
            if (entry.hasComponents()) {
                encoded.add("components", entry.components());
            }

            // result() instead of resultOrPartial(): a partial decode silently
            // strips the component that failed, which is how a kit lost every
            // enchantment while still producing an item. Skipping the item is
            // loud and recoverable; a stripped item is neither.
            DataResult<ItemStack> decoded = ItemStack.CODEC.parse(ops, encoded);
            Optional<ItemStack> parsed = decoded.result();
            if (parsed.isEmpty() || parsed.get().isEmpty()) {
                LOGGER.warn("[PrimeBot] kit '{}' item '{}' in {} rejected by item codec: {}",
                        kit.id(), itemId, entry.slot().token(),
                        decoded.error().map(DataResult.Error::message).orElse("unknown error"));
                continue;
            }

            ItemStack stack = parsed.get();
            stack.setCount(count);
            inventory.setStack(entry.slot().inventoryIndex(), stack);
        }

        // The kit carries the original hotbar selection, so a ClientKits loadout
        // keeps its sword in the slot the author used instead of always slot 0.
        inventory.selectedSlot = kit.selectedHotbar();
    }
}
