package com.frameflags.unstablepvppractice.primebot.tuning;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryOps;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Turns a live player inventory into a {@link KitDefinition}, and copies one
 * player's inventory onto another without touching the source.
 *
 * <p>Items are encoded with the vanilla {@link ItemStack#CODEC} rather than
 * rebuilt by hand, so enchantments, potion contents, charged projectiles and
 * modded components survive the round-trip. The codec is also the authority on
 * stack limits: an oversized source stack is rejected instead of silently
 * changing its count.
 *
 * <p>Capture stores only non-empty slots. The selected hotbar is preserved when
 * it holds an item; otherwise the first occupied hotbar slot is selected,
 * because a non-empty kit must point at a real weapon or tool.
 */
public final class KitCapture {

    private static final int INVENTORY_SIZE = 41;

    private KitCapture() {}

    public static KitDefinition capture(ServerPlayerEntity player, String kitId)
            throws TuningValidationException {
        Objects.requireNonNull(player, "player");
        if (kitId == null || kitId.isBlank()) {
            throw new TuningValidationException("kit id must not be blank");
        }

        PlayerInventory inventory = player.getInventory();
        List<KitEntry> entries = new ArrayList<>();
        DynamicOps<JsonElement> ops = RegistryOps.of(
                JsonOps.INSTANCE, player.getEntityWorld().getRegistryManager());

        for (int index = 0; index < INVENTORY_SIZE; index++) {
            ItemStack stack = inventory.getStack(index);
            if (stack.isEmpty()) {
                continue;
            }

            String token = KitSlot.tokenForIndex(index);
            JsonObject encoded = encode(stack, token, ops);
            JsonElement id = encoded.get("id");
            if (id == null || !id.isJsonPrimitive()) {
                throw new TuningValidationException("encoded item in " + token + " has no id");
            }
            int count = encoded.has("count") ? encoded.get("count").getAsInt() : 1;
            JsonObject components = encoded.has("components") && encoded.get("components").isJsonObject()
                    ? encoded.getAsJsonObject("components")
                    : new JsonObject();

            try {
                entries.add(new KitEntry(KitSlot.parse(token), id.getAsString(), count, components));
            } catch (IllegalArgumentException e) {
                throw new TuningValidationException(token + ": " + e.getMessage(), e);
            }
        }

        if (entries.isEmpty()) {
            throw new TuningValidationException("inventory is empty");
        }

        int selected = selectHotbar(inventory);
        try {
            return new KitDefinition(kitId, entries, selected);
        } catch (IllegalArgumentException e) {
            throw new TuningValidationException("kit: " + e.getMessage(), e);
        }
    }

    /**
     * Copies every inventory slot, including armor and offhand, onto the
     * destination. The source is read-only: each stack is copied before it is
     * written, so damaging or consuming the bot's copy cannot mutate the
     * player's item.
     *
     * @return the number of non-empty slots copied
     */
    public static int copyInventory(ServerPlayerEntity source, ServerPlayerEntity destination) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(destination, "destination");
        if (source == destination) {
            throw new IllegalArgumentException("source and destination must differ");
        }

        PlayerInventory from = source.getInventory();
        PlayerInventory to = destination.getInventory();
        to.clear();

        int copied = 0;
        int limit = Math.min(from.size(), to.size());
        for (int index = 0; index < limit; index++) {
            ItemStack stack = from.getStack(index);
            if (!stack.isEmpty()) {
                to.setStack(index, stack.copy());
                copied++;
            }
        }
        to.selectedSlot = from.selectedSlot;
        return copied;
    }

    private static int selectHotbar(PlayerInventory inventory) throws TuningValidationException {
        int selected = inventory.selectedSlot;
        if (!inventory.getStack(selected).isEmpty()) {
            return selected;
        }
        for (int index = 0; index < 9; index++) {
            if (!inventory.getStack(index).isEmpty()) {
                return index;
            }
        }
        throw new TuningValidationException("inventory has no hotbar item to select");
    }

    private static JsonObject encode(ItemStack stack, String token, DynamicOps<JsonElement> ops)
            throws TuningValidationException {
        DataResult<JsonElement> result = ItemStack.CODEC.encodeStart(ops, stack);
        JsonElement encoded = result.result().orElseThrow(() -> new TuningValidationException(
                "could not encode " + token + ": "
                        + result.error().map(DataResult.Error::message).orElse("unknown error")));
        if (!encoded.isJsonObject()) {
            throw new TuningValidationException("encoded item in " + token + " is not an object");
        }
        return encoded.getAsJsonObject();
    }
}
