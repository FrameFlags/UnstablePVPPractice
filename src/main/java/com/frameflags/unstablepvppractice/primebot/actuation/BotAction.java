package com.frameflags.unstablepvppractice.primebot.actuation;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.util.Objects;

/**
 * Represents an atomic, one-shot action executed on the player entity.
 *
 * <p>Unlike continuous movement inputs, a {@code BotAction} executes exactly once
 * and is then immediately discarded.
 */
@FunctionalInterface
public interface BotAction {

    /**
     * Executes the action on the target player entity.
     *
     * @param player the player entity executing the action
     */
    void execute(ServerPlayerEntity player);

    // ── Concrete Action Implementations ─────────────────────────────────

    /**
     * Executes a vanilla player melee attack against a target entity.
     */
    record Attack(Entity target) implements BotAction {
        public Attack {
            Objects.requireNonNull(target, "target");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved() || target.isRemoved()) return;
            player.attack(target);
            player.swingHand(Hand.MAIN_HAND);
        }
    }

    /**
     * Punches the crystal above a known base, resolving the entity when the
     * action runs.
     *
     * <p>A crystal placed by {@link InteractBlock} is spawned inside the same
     * drain but does not exist when the hazard scan runs, so it cannot be
     * passed by reference the way {@link Attack} does. Queue the placement
     * first and this second: that is the use-then-attack pair a client sends
     * in one tick, and it is what stops the opponent from popping our crystal
     * before our own swing lands.
     */
    record AttackCrystal(BlockPos base) implements BotAction {
        public AttackCrystal {
            Objects.requireNonNull(base, "base");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            // Vanilla's own placement volume: [base.y+1, base.y+3].
            Box volume = new Box(
                    base.getX(), base.getY() + 1.0, base.getZ(),
                    base.getX() + 1.0, base.getY() + 3.0, base.getZ() + 1.0);
            BlockPos above = base.up();
            for (EndCrystalEntity crystal : player.getEntityWorld().getEntitiesByClass(
                    EndCrystalEntity.class, volume, EndCrystalEntity::isAlive)) {
                // Neighbouring bases can overlap the volume; the crystal this
                // placement made is the one standing in the cell above it.
                if (!crystal.getBlockPos().equals(above)) continue;
                player.attack(crystal);
                player.swingHand(Hand.MAIN_HAND);
                return;
            }
        }
    }

    /**
     * Uses the item currently held in the specified hand (e.g. eating, shooting bow, throwing pearl).
     */
    record UseItem(Hand hand) implements BotAction {
        public UseItem {
            Objects.requireNonNull(hand, "hand");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            ItemStack stack = player.getStackInHand(hand);
            player.interactionManager.interactItem(player, player.getEntityWorld(), stack, hand);
        }
    }

    /**
     * Uses an item whose vanilla handler raycasts from the entity's look
     * vector instead of accepting a hit result (buckets do).
     *
     * <p>The look is re-applied here because actions drain after the actuation
     * rotation pass, and a controller that aimed later in the tick would
     * otherwise move the ray off the block the planner picked.
     */
    record UseItemAt(Hand hand, float yaw, float pitch) implements BotAction {
        public UseItemAt {
            Objects.requireNonNull(hand, "hand");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.setYaw(yaw);
            player.setPitch(pitch);
            player.setHeadYaw(yaw);
            player.setBodyYaw(yaw);
            ItemStack stack = player.getStackInHand(hand);
            player.interactionManager.interactItem(player, player.getEntityWorld(), stack, hand);
        }
    }

    /**
     * Cancels the current item use without firing {@code onStoppedUsing}.
     *
     * <p>This is the lower-the-shield / abort-eating primitive: vanilla's
     * {@code clearActiveItem()} drops the active stack, the item-use timer and
     * the using flag, but does not run the release path that throwables and
     * bows hang their action on.
     */
    record ClearActiveItem() implements BotAction {
        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.clearActiveItem();
        }
    }

    /**
     * Ends the current item use through vanilla's release path.
     *
     * <p>This is the fire-the-bow primitive: {@code stopUsingItem()} runs
     * {@code onStoppedUsing}, which is where {@code BowItem} spawns the arrow.
     * Use {@link ClearActiveItem} to abort a draw without firing.
     */
    record ReleaseUseItem() implements BotAction {
        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.stopUsingItem();
        }
    }

    /**
     * Interacts with an entity in the world (e.g. mounting, shearing, trading).
     */
    record InteractEntity(Entity target, Hand hand) implements BotAction {
        public InteractEntity {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(hand, "hand");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved() || target.isRemoved()) return;
            player.interact(target, hand);
        }
    }

    /**
     * Interacts with or places a block at the specified hit position.
     */
    record InteractBlock(Hand hand, BlockHitResult hitResult) implements BotAction {
        public InteractBlock {
            Objects.requireNonNull(hand, "hand");
            Objects.requireNonNull(hitResult, "hitResult");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            ItemStack stack = player.getStackInHand(hand);
            player.interactionManager.interactBlock(
                    player, player.getEntityWorld(), stack, hand, hitResult);
        }
    }

    /**
     * Selects an active hotbar slot index (0 through 8).
     */
    record SelectHotbarSlot(int slot) implements BotAction {
        public SelectHotbarSlot {
            if (slot < 0 || slot > 8) {
                throw new IllegalArgumentException(
                        "Hotbar slot must be in range [0, 8], but was " + slot);
            }
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.getInventory().selectedSlot = slot;
        }
    }

    /**
     * Deploys the equipped glider through the vanilla gate.
     *
     * <p>{@code checkGliding()} verifies the chest slot, ground state and
     * levitation rules before setting the glide flag, so the controller never
     * forces an illegal glide state.
     */
    record StartGliding() implements BotAction {
        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.checkFallFlying();
        }
    }

    /**
     * Ends an active glide without touching the equipped chest item.
     */
    record StopGliding() implements BotAction {
        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.stopFallFlying();
        }
    }

    /**
     * Symmetric chest/hotbar swap used by the elytra-mace dance.
     *
     * <p>Armor slots cannot go through {@code PlayerInventory.swapSlotWithHotbar};
     * that helper only knows main-section slots. This action copies both stacks
     * out first, then writes the chest through {@code equipStack} so vanilla's
     * equip hooks still run.
     */
    record SwapChestWithHotbar(int slot) implements BotAction {
        public SwapChestWithHotbar {
            if (slot < 0 || slot > 8) {
                throw new IllegalArgumentException(
                        "Hotbar slot must be in range [0, 8], but was " + slot);
            }
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            ItemStack chest = player.getEquippedStack(EquipmentSlot.CHEST).copy();
            ItemStack hotbar = player.getInventory().getStack(slot).copy();
            player.equipStack(EquipmentSlot.CHEST, hotbar);
            player.getInventory().setStack(slot, chest);
        }
    }

    /**
     * Swaps a main inventory stack into the offhand and the old offhand item back.
     *
     * <p>This is the totem pre-arm primitive: vanilla's death-protection check
     * only searches the hands, so a totem anywhere else saves nobody. The
     * source may be any of the 36 main slots, hotbar included: a real player
     * digs a totem out of the backpack, not only off the quick bar. Both stacks
     * are copied out first, and an empty source is a no-op so a stale queue
     * entry can never delete the offhand item.
     */
    record SwapOffhandWithSlot(int slot) implements BotAction {
        public SwapOffhandWithSlot {
            if (slot < 0 || slot > 35) {
                throw new IllegalArgumentException(
                        "Inventory slot must be in range [0, 35], but was " + slot);
            }
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            PlayerInventory inventory = player.getInventory();
            ItemStack source = inventory.getStack(slot).copy();
            if (source.isEmpty()) return;
            ItemStack offhand = inventory.getStack(PlayerInventory.OFF_HAND_SLOT).copy();
            inventory.setStack(PlayerInventory.OFF_HAND_SLOT, source);
            inventory.setStack(slot, offhand);
        }
    }

    /**
     * Swaps one backpack stack into a hotbar cell and the hotbar stack back.
     *
     * <p>This is how a bot "drags an item onto the quick bar". The source may
     * be any main-inventory slot; the destination must be hotbar. Both stacks
     * are copied out first, and an empty source is a no-op, so a stale queue
     * entry can never rearrange or delete items.
     */
    record SwapInventoryWithHotbarSlot(int inventorySlot, int hotbarSlot) implements BotAction {
        public SwapInventoryWithHotbarSlot {
            if (inventorySlot < 0 || inventorySlot >= 36) {
                throw new IllegalArgumentException(
                        "Inventory slot must be in range [0, 35], but was " + inventorySlot);
            }
            if (hotbarSlot < 0 || hotbarSlot > 8) {
                throw new IllegalArgumentException(
                        "Hotbar slot must be in range [0, 8], but was " + hotbarSlot);
            }
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            PlayerInventory inventory = player.getInventory();
            ItemStack source = inventory.getStack(inventorySlot).copy();
            if (source.isEmpty()) return;
            ItemStack hotbar = inventory.getStack(hotbarSlot).copy();
            inventory.setStack(hotbarSlot, source);
            inventory.setStack(inventorySlot, hotbar);
        }
    }

    /**
     * Swaps one main-inventory stack onto an armor slot and the worn item back.
     *
     * <p>{@code PlayerInventory.setStack} is the path {@code KitApplier} uses at
     * spawn: the armor indices are the vanilla ones (feet 36, legs 37, chest 38,
     * head 39). Both stacks are copied out first so neither slot is left holding
     * the other's live reference. An empty source is a no-op, never a way to
     * delete the worn item.
     */
    record EquipArmor(int sourceIndex, EquipmentSlot target) implements BotAction {
        public EquipArmor {
            if (sourceIndex < 0 || sourceIndex >= 36) {
                throw new IllegalArgumentException(
                        "Armor source must be a main inventory index in [0, 35], but was " + sourceIndex);
            }
            if (armorIndex(target) < 0) {
                throw new IllegalArgumentException("Not an armor slot: " + target);
            }
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            PlayerInventory inventory = player.getInventory();
            ItemStack candidate = inventory.getStack(sourceIndex);
            if (candidate.isEmpty()) return;
            int wornIndex = armorIndex(target);
            ItemStack worn = inventory.getStack(wornIndex).copy();
            inventory.setStack(wornIndex, candidate.copy());
            inventory.setStack(sourceIndex, worn);
        }

        private static int armorIndex(EquipmentSlot slot) {
            if (slot == null) return -1;
            return switch (slot) {
                case FEET -> 36;
                case LEGS -> 37;
                case CHEST -> 38;
                case HEAD -> 39;
                default -> -1;
            };
        }
    }

    /**
     * Swings the specified hand (for visual animation or breaking reset).
     */
    record SwingHand(Hand hand) implements BotAction {
        public SwingHand {
            Objects.requireNonNull(hand, "hand");
        }

        @Override
        public void execute(ServerPlayerEntity player) {
            if (player == null || player.isRemoved()) return;
            player.swingHand(hand);
        }
    }
}
