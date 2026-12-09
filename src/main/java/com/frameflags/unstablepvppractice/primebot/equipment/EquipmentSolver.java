package com.frameflags.unstablepvppractice.primebot.equipment;

import net.minecraft.entity.EquipmentSlot;

import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

import java.util.List;
import java.util.function.Predicate;

/**
 * Pure selection policy for the mainhand and for armor upgrades.
 *
 * <p>There used to be two selection rules that could disagree: the defense
 * controller picked the highest raw attack damage for shield breaking, and the
 * melee controller simply refused to fight unless the current slot happened to
 * hold a weapon. Both now ask this class, so the two passes cannot fight over
 * the slot. See {@code docs/superpowers/specs/2026-10-29-phase-17-equipment-selection-design.md}.
 *
 * <p>No Minecraft world state is read here: the snapshot already carries every
 * number the decision needs, which keeps every rule a unit-test row.
 */
public final class EquipmentSolver {

    /** A candidate must beat the worn item by more than this to be swapped in. */
    public static final double SWAP_MARGIN = 0.01;

    /**
     * Remaining durability below this fraction starts to discount the weapon.
     * A blade that will break mid-duel is not worth holding even if its raw
     * damage is higher.
     */
    public static final double WORN_DURABILITY = 0.25;

    private EquipmentSolver() {
    }

    /**
     * Plans at most one mainhand selection and one armor swap for this tick.
     *
     * @param inventory      this tick's snapshot, or {@code null} before the first scan
     * @param winner         the decision engine's winning goal
     * @param mainhandLocked true when another controller legitimately owns the slot
     *                       this tick (blocking, guard window, mace dive, pearl)
     */
    public static EquipmentPlan solve(InventorySnapshot inventory, GoalType winner, boolean mainhandLocked) {
        return solve(inventory, winner, mainhandLocked, true);
    }

    /**
     * Plans at most one mainhand selection and one armor swap for this tick.
     *
     * @param inventory      this tick's snapshot, or {@code null} before the first scan
     * @param winner         the decision engine's winning goal
     * @param mainhandLocked true when another controller legitimately owns the slot
     *                       this tick (blocking, guard window, mace dive, pearl)
     * @param keepUtilityWear keep utility wear (elytra, pumpkin) on instead of
     *                       upgrading that slot; false on the ground so an
     *                       elytra left over from a dive gets swapped back to
     *                       the chestplate the bot is carrying
     */
    public static EquipmentPlan solve(InventorySnapshot inventory, GoalType winner,
                                      boolean mainhandLocked, boolean keepUtilityWear) {
        if (inventory == null) {
            return EquipmentPlan.NONE;
        }

        int mainhand = -1;
        if (!mainhandLocked) {
            int best = desiredMainhandSlot(inventory, winner);
            // Re-selecting the slot that is already held would enqueue an action
            // every tick for no change; the actuator should only see real swaps.
            if (best >= 0 && best != inventory.selectedHotbarSlot()) {
                mainhand = best;
            }
        }

        for (EquipmentSlot target : InventorySnapshot.ARMOR_ORDER) {
            int source = bestArmorIndex(inventory, target, keepUtilityWear);
            if (source >= 0) {
                return new EquipmentPlan(mainhand, target, source);
            }
        }
        return new EquipmentPlan(mainhand, null, -1);
    }

    /**
     * True when another controller legitimately owns the mainhand this tick.
     *
     * <p>Defense posture is the one that bit in practice: while the guard is
     * going up, defense has queued the shield slot and a selection here would
     * overwrite it in the same action queue drain, so the shield never rises.
     */
    public static boolean mainhandLocked(boolean blocking, boolean defensePosture,
                                         boolean maceEngaged, boolean pearlActive) {
        return blocking || defensePosture || maceEngaged || pearlActive;
    }

    /**
     * True when the selected hotbar cell holds nothing.
     *
     * <p>An empty selected cell is never a legitimate resting state: every
     * attack, use and block reads the selected item. A controller that stages
     * an item (pearl, wind charge, potion, food) and drains the stack can leave
     * the hand empty, and recorded fights showed 731-1508 empty-slot ticks per
     * match, so the equip pass checks this every tick.
     */
    public static boolean selectedSlotEmpty(InventorySnapshot inventory) {
        if (inventory == null) {
            return false;
        }
        List<ItemDescriptor> main = inventory.mainInventory();
        int selected = inventory.selectedHotbarSlot();
        return selected >= 0 && selected < main.size() && main.get(selected).empty();
    }

    /**
     * Context fallback for an empty selected cell, or {@code -1}.
     *
     * <p>Preference order: the best strike weapon (hotbar or backpack; the
     * caller stages a backpack one), then any non-empty hotbar item so the bot
     * can at least block, eat or throw. Returns the selected cell's own index
     * never: an empty cell is not a fallback.
     */
    public static int fallbackSlot(InventorySnapshot inventory) {
        if (inventory == null) {
            return -1;
        }
        int strike = bestStrikeSlot(inventory);
        if (strike >= 0) {
            return strike;
        }
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < 9 && slot < main.size(); slot++) {
            if (!main.get(slot).empty()) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Main-inventory slot this goal wants in hand, or {@code -1} when another
     * controller owns the choice.
     *
     * <p>Pursuit counts as melee because the bot usually arrives at range holding
     * whatever it last used, and the swap costs a tick exactly when the first hit
     * matters. Shield breaking wants the axe even before defense queues it: a
     * sword into a raised shield is wasted. Explosive assault belongs here too:
     * the hazard pass spends the mainhand on a crystal or anchor for a tick, and
     * the bot has to come back with a weapon or the follow-up never happens.
     * Sustain needs the blade between bites: the consume pass only claims the
     * hand while a bite is live, and the 20-tick post-bite cooldown is free
     * damage if the bot is still at sword range. Ranged and mace goals are
     * excluded because those controllers select their own item immediately
     * before use and would be overwritten here.
     */
    public static int desiredMainhandSlot(InventorySnapshot inventory, GoalType winner) {
        if (winner == null) {
            return -1;
        }
        return switch (winner) {
            case MELEE_ENGAGE, PURSUIT, EXPLOSIVE_ASSAULT, SUSTAIN, EMERGENCY_SURVIVAL ->
                    bestStrikeSlot(inventory);
            case SHIELD_BREAK -> {
                int axe = bestMeleeSlot(inventory, true);
                // A kit without an axe still has to swing something at a shield.
                yield axe >= 0 ? axe : bestStrikeSlot(inventory);
            }
            // The opener must actually hold a mace: recorded fights showed
            // MACE_DIVE winning for hundreds of ticks with a sword in hand.
            case MACE_DIVE -> bestMaceSlot(inventory);
            default -> -1;
        };
    }

    /** Main-inventory slot of the first smash-capable item, or -1. */
    private static int bestMaceSlot(InventorySnapshot inventory) {
        List<ItemDescriptor> items = inventory.mainInventory();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).capabilities().contains(ItemCapability.SMASH_ATTACK)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Highest-DPS {@code MELEE_STRIKE} main-inventory slot, or {@code -1}.
     *
     * <p>Damage per second, not damage per hit: an axe hits harder but recovers
     * slower, and the melee rhythm always swings at full charge, so the steady
     * state is what matters.
     */
    public static int bestStrikeSlot(InventorySnapshot inventory) {
        return bestSlot(inventory, descriptor -> true);
    }

    /**
     * Best main-inventory slot that can strike, optionally restricted to
     * shield-breaking weapons, or {@code -1}.
     *
     * <p>Scans all 36 slots, hotbar first; a backpack weapon is reported as
     * its inventory index and the caller stages it into a hotbar cell. The
     * defense controller owns the shield-break sequence and asks this method
     * so both passes share one scorer.
     */
    public static int bestMeleeSlot(InventorySnapshot inventory, boolean shieldBreak) {
        return bestSlot(inventory, descriptor ->
                descriptor.capabilities().contains(ItemCapability.SHIELD_BREAK) == shieldBreak);
    }

    /**
     * Best main-inventory slot that can smash, or {@code -1}.
     *
     * <p>Scans all 36 slots, hotbar first. Same scorer as {@link #bestMeleeSlot}
     * but filtered for {@link ItemCapability#SMASH_ATTACK}, so the stun-slam
     * follow-through (axe disables the shield, mace lands the smash) picks the
     * mace over a faster-but-blunter sword.
     */
    public static int bestSmashSlot(InventorySnapshot inventory) {
        return bestSlot(inventory, descriptor ->
                descriptor.capabilities().contains(ItemCapability.SMASH_ATTACK));
    }

    private static int bestSlot(InventorySnapshot inventory, Predicate<ItemDescriptor> filter) {
        if (inventory == null) {
            return -1;
        }
        // Hotbar first: an already-quick-barred blade beats an identical
        // backpack one because the staging swap would be pure waste.
        List<ItemDescriptor> main = inventory.mainInventory();
        int best = -1;
        double bestDps = 0.0;
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (!descriptor.capabilities().contains(ItemCapability.MELEE_STRIKE) || !filter.test(descriptor)) {
                continue;
            }
            double dps = meleeDps(descriptor);
            // A spent weapon scores zero and must never win by being first.
            if (dps <= 0.0) {
                continue;
            }
            if (dps > bestDps) {
                bestDps = dps;
                best = slot;
            }
        }
        return best;
    }

    /**
     * Main inventory index of the best upgrade for one armor slot, or {@code -1}.
     *
     * <p>A non-empty worn item with no armor value is deliberate utility wear
     * (an elytra, a carved pumpkin). The mace controller owns the elytra swap,
     * so the policy never pulls such an item off mid-dive.
     */
    public static int bestArmorIndex(InventorySnapshot inventory, EquipmentSlot target) {
        return bestArmorIndex(inventory, target, true);
    }

    /**
     * Main inventory index of the best upgrade for one armor slot, or {@code -1}.
     *
     * @param keepUtilityWear when true, a non-empty worn item with no armor
     *                        value is deliberate utility wear (an elytra, a
     *                        carved pumpkin) and is never pulled off. When
     *                        false the slot is upgradeable like any other, so a
     *                        bot that landed still wearing its dive elytra puts
     *                        the chestplate back on.
     */
    public static int bestArmorIndex(InventorySnapshot inventory, EquipmentSlot target,
                                     boolean keepUtilityWear) {
        if (inventory == null || target == null) {
            return -1;
        }
        ItemDescriptor worn = inventory.armor().get(target);
        if (keepUtilityWear && worn != null && !worn.empty() && worn.armor() <= 0.0) {
            return -1;
        }

        double bestScore = protectionScore(worn) + SWAP_MARGIN;
        int best = -1;
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int index = 0; index < main.size(); index++) {
            ItemDescriptor candidate = main.get(index);
            if (candidate == null || candidate.empty()) {
                continue;
            }
            if (candidate.equipmentSlot().orElse(null) != target) {
                continue;
            }
            double score = protectionScore(candidate);
            if (score > bestScore) {
                bestScore = score;
                best = index;
            }
        }
        return best;
    }

    /**
     * Steady-state damage per second of a melee item.
     *
     * <p>{@code cooldownTicks} is clamped to one: a descriptor without an attack
     * speed must not divide by zero. Sharpness is folded in because two otherwise
     * equal swords are not equal: the enchanted one is the better blade.
     */
    public static double meleeDps(ItemDescriptor descriptor) {
        if (descriptor == null || descriptor.empty()) {
            return 0.0;
        }
        double damage = descriptor.attackDamage() + sharpnessBonus(descriptor.sharpnessLevel());
        return damage * 20.0 / Math.max(1, descriptor.cooldownTicks()) * durabilityFactor(descriptor);
    }

    /**
     * Vanilla Sharpness damage bonus: 1.0 at level one, then 0.5 per level.
     *
     * <p>Read from the 1.21.11 data pack
     * ({@code data/minecraft/enchantment/sharpness.json}: linear, base 1.0,
     * 0.5 per level above the first), not assumed from an older version.
     */
    public static double sharpnessBonus(int level) {
        return level <= 0 ? 0.0 : 0.5 * level + 0.5;
    }

    /**
     * Fraction of durability left, with unbreakable items counted as full.
     */
    public static double durabilityRatio(ItemDescriptor descriptor) {
        if (descriptor == null || descriptor.maxDamage() <= 0) {
            return 1.0;
        }
        int remaining = descriptor.maxDamage() - descriptor.damage();
        return Math.max(0.0, Math.min(1.0, remaining / (double) descriptor.maxDamage()));
    }

    /**
     * Discount applied to a nearly spent weapon: full value above
     * {@link #WORN_DURABILITY}, linear to zero at breakage.
     *
     * <p>This is a tie-breaker, not a survival model: a fresh weapon of the same
     * tier should always be preferred, but a worn blade still beats fists.
     */
    public static double durabilityFactor(ItemDescriptor descriptor) {
        return Math.min(1.0, durabilityRatio(descriptor) / WORN_DURABILITY);
    }

    /**
     * True when the offhand holds a raised-guard item.
     *
     * <p>The imported kits keep the shield in the offhand, which leaves the
     * mainhand free for the weapon. The defense pass uses this instead of
     * looking for a hotbar shield, and never moves the offhand item.
     */
    public static boolean offhandBlocks(InventorySnapshot inventory) {
        return inventory != null
                && inventory.offhand().capabilities().contains(ItemCapability.DEFENSE_BLOCK);
    }

    /**
     * Monotone ordering proxy for EPF, not the damage-reduction formula.
     *
     * <p>Real protection depends on the damage type and the source entity, which
     * this layer does not have. For "which of these two items is better" the
     * ordering is all that matters: armor points, toughness at half weight, and
     * protection levels at double weight.
     */
    public static double protectionScore(ItemDescriptor descriptor) {
        if (descriptor == null || descriptor.empty()) {
            return 0.0;
        }
        return descriptor.armor()
                + 0.5 * descriptor.armorToughness()
                + 2.0 * descriptor.protectionLevel();
    }
}
