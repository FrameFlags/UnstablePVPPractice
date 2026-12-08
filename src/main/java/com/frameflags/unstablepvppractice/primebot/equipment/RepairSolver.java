package com.frameflags.unstablepvppractice.primebot.equipment;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.util.Identifier;

import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

import java.util.List;

/**
 * Pure policy for topping up worn Mending armor with thrown experience bottles.
 *
 * <p>The bot only has to get the bottle out of the hand. Vanilla breaks the
 * bottle into experience orbs and its Mending hook repairs a random enchanted
 * piece by two durability per orb, so the choice of piece is not ours to make
 * and the decision narrows to when to throw.
 *
 * <p>One bottle is a top-up, not a rebuild: netherite armor has hundreds of
 * durability and a bottle yields a handful of points. The throw is throttled so
 * a nearly spent set does not eat the whole stack inside a second.
 *
 * <p>No world state is read here; every rule is a unit-test row.
 */
public final class RepairSolver {

    /** Throw when any worn Mending piece is below this fraction of durability. */
    public static final double REPAIR_BELOW = EquipmentSolver.WORN_DURABILITY;

    /** Ticks between throws, so the orbs of one bottle land before the next. */
    public static final int THROW_COOLDOWN = 20;

    /**
     * Pitch for throwing straight down. Vanilla breaks the bottle into orbs on
     * impact, so a downward throw drops them at the bot's feet inside pickup
     * radius, while a horizontal throw leaves them where the bottle lands.
     */
    public static final float THROW_PITCH = 90.0F;

    private static final Identifier BOTTLE_ID = Identifier.of("minecraft", "experience_bottle");

    private RepairSolver() {
    }

    /**
     * True for the goals where the main hand is doing work that matters more
     * than a few points of durability. Repairing mid-fight trades the weapon for
     * a top-up; the bot repairs in the gaps instead.
     */
    public static boolean combatGoal(GoalType goal) {
        return switch (goal) {
            case EMERGENCY_SURVIVAL, MELEE_ENGAGE, PURSUIT, SHIELD_BREAK,
                 RANGED_SUPPRESSION, MACE_DIVE, EXPLOSIVE_ASSAULT -> true;
            case IDLE, SUSTAIN, LOOT_ECONOMY -> false;
        };
    }

    /**
     * Plans at most one bottle throw for this tick.
     *
     * @param inventory     this tick's snapshot, or {@code null} before the first scan
     * @param goal          the winning goal from the decision pass, or {@code null}
     * @param mainhandLocked another controller owns the slot this tick
     * @param usingItem     the bot is mid-use (eating, drawing, blocking)
     * @param cooldownTicks ticks left on our own throw cadence
     */
    public static Plan solve(InventorySnapshot inventory,
                             GoalType goal,
                             boolean mainhandLocked,
                             boolean usingItem,
                             int cooldownTicks) {
        if (inventory == null || goal == null || combatGoal(goal)
                || mainhandLocked || usingItem || cooldownTicks > 0) {
            return Plan.NONE;
        }
        if (!hasWornMendingArmor(inventory)) {
            return Plan.NONE;
        }
        int bottle = slotOf(inventory);
        return bottle < 0 ? Plan.NONE : new Plan(bottle);
    }

    private static boolean hasWornMendingArmor(InventorySnapshot inventory) {
        for (EquipmentSlot slot : InventorySnapshot.ARMOR_ORDER) {
            ItemDescriptor piece = inventory.armor().get(slot);
            if (piece == null || piece.empty() || !piece.mending()) continue;
            if (EquipmentSolver.durabilityRatio(piece) < REPAIR_BELOW) return true;
        }
        return false;
    }

    /**
     * First main-inventory slot holding a bottle. A hotbar stack wins because the
     * hotbar is the front of the list; a backpack stack is returned as its
     * main-inventory index and the caller stages it with {@code holdInHand}.
     */
    private static int slotOf(InventorySnapshot inventory) {
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (descriptor.empty() || descriptor.count() <= 0) continue;
            if (BOTTLE_ID.equals(descriptor.itemId())) return slot;
        }
        return -1;
    }

    /** One planned throw, or none. */
    public record Plan(int bottleSlot) {
        public static final Plan NONE = new Plan(-1);

        public boolean throwsBottle() {
            return bottleSlot >= 0;
        }
    }
}