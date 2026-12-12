package com.frameflags.unstablepvppractice.primebot.equipment;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;

import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;

/**
 * Per-bot bridge between the decision pass and {@link EquipmentSolver}.
 *
 * <p>Runs immediately before the melee controller, after every controller that
 * can legitimately take the mainhand (hazard, pearl, mace) and after defense's
 * shield-break selection. That ordering is what keeps two passes from writing
 * the same slot on the same tick.
 *
 * <p>Mainhand selection is suppressed while another controller owns the slot:
 * blocking, defense holding the shield (guard window, raise, keep, pre-raise
 * sustain), an engaged mace opener, or an active pearl. Armor upgrades are
 * independent of the goal and apply at most one per tick, in
 * feet-legs-chest-head order.
 */
public final class EquipmentController {

    private long selections;
    private long armorSwaps;
    private int repairCooldown;
    private long repairs;
    private long emptyHandRecoveries;
    private int emptySelectedTicks;
    private EquipmentPlan lastPlan = EquipmentPlan.NONE;

    /**
     * How long an empty selected cell may stay empty while another controller
     * owns the mainhand before the guard takes the hand back. A staged action
     * (pearl throw, potion, bite) is one or two ticks; ten is already generous
     * and still far below the recorded 731-1508 empty ticks.
     */
    public static final int EMPTY_HAND_RECOVERY_TICKS = 10;

    /**
     * Executes the equip pass for one bot for this tick.
     *
     * @param self            the bot's live player entity
     * @param inventory       this tick's inventory snapshot
     * @param decision        this tick's decision snapshot
     * @param defenseLocksMainhand defense wants the shield in hand (guard window,
     *                        raise, keep, or the pre-raise sustain window)
     * @param maceEngaged     the mace opener owns the slot and movement
     * @param pearlActive     a pearl is in flight
     * @param actuator        the bot's actuator
     */
    public void tick(ServerPlayerEntity self,
                     InventorySnapshot inventory,
                     DecisionSnapshot decision,
                     boolean defenseLocksMainhand,
                     boolean maceEngaged,
                     boolean pearlActive,
                     PrimeBotActuator actuator) {
        if (self == null || self.isRemoved() || inventory == null
                || decision == null || actuator == null) {
            lastPlan = EquipmentPlan.NONE;
            return;
        }

        boolean mainhandLocked = EquipmentSolver.mainhandLocked(
                // An offhand guard leaves the mainhand free to swap and swing.
                self.isBlocking() && self.getActiveHand() == Hand.MAIN_HAND,
                defenseLocksMainhand, maceEngaged, pearlActive);
        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        // Utility wear (an elytra) is kept only while it is doing its job:
        // gliding, or airborne during a mace dive that may start one. Once the
        // bot stands on the ground the chest slot is a normal armor upgrade
        // again, so it puts the chestplate back on even mid-episode.
        boolean keepUtilityWear = self.isFallFlying()
                || (maceEngaged && !self.isOnGround());
        EquipmentPlan plan = EquipmentSolver.solve(inventory, winner, mainhandLocked, keepUtilityWear);

        // Empty-hand guard (E1): an empty selected cell is never acceptable
        // while something usable exists. Recovery is bounded even while
        // another controller owns the mainhand: after EMPTY_HAND_RECOVERY_TICKS
        // the owner is demonstrably not using it (recorded fights held an
        // empty cell for 731-1508 ticks).
        if (EquipmentSolver.selectedSlotEmpty(inventory)) {
            emptySelectedTicks++;
        } else {
            emptySelectedTicks = 0;
        }
        if (!plan.selectsMainhand()
                && EquipmentSolver.selectedSlotEmpty(inventory)
                && (!mainhandLocked || emptySelectedTicks >= EMPTY_HAND_RECOVERY_TICKS)) {
            int fallback = EquipmentSolver.fallbackSlot(inventory);
            if (fallback >= 0) {
                plan = new EquipmentPlan(fallback, plan.armorSlot(), plan.armorSource());
                emptyHandRecoveries++;
            }
        }
        lastPlan = plan;

        if (plan.selectsMainhand()) {
            // A backpack weapon is staged into the selected cell first; the
            // plan carries the inventory index, not a hotbar one.
            actuator.holdInHand(plan.mainhandSlot(), inventory.selectedHotbarSlot());
            selections++;
        }
        // A swap would still land after the use started, so eating is never
        // interrupted by an armor upgrade; the next idle tick picks it up.
        if (plan.swapsArmor() && !self.isUsingItem()
                && actuator.equipArmor(plan.armorSource(), plan.armorSlot())) {
            armorSwaps++;
        }
        // A throw is last: the equip plan above may have just selected the
        // hand, and swapping it out again for armor would waste both actions.
        if (repairCooldown > 0) {
            repairCooldown--;
        }
        if (!plan.selectsMainhand() && !plan.swapsArmor()) {
            RepairSolver.Plan repair = RepairSolver.solve(
                    inventory, winner, mainhandLocked, self.isUsingItem(), repairCooldown);
            if (repair.throwsBottle()) {
                actuator.holdInHand(repair.bottleSlot(), inventory.selectedHotbarSlot());
                if (actuator.useItemAt(Hand.MAIN_HAND, self.getYaw(), RepairSolver.THROW_PITCH)) {
                    repairCooldown = RepairSolver.THROW_COOLDOWN;
                    repairs++;
                }
            }
        }
    }

    /** Drops per-life state and counters; call on destroy and respawn. */
    public void reset() {
        selections = 0;
        armorSwaps = 0;
        repairCooldown = 0;
        repairs = 0;
        emptyHandRecoveries = 0;
        emptySelectedTicks = 0;
        lastPlan = EquipmentPlan.NONE;
    }

    /** Mainhand selections performed since the last reset. */
    public long getSelections() {
        return selections;
    }

    /** Armor swaps performed since the last reset. */
    public long getArmorSwaps() {
        return armorSwaps;
    }

    /** XP-bottle throws performed since the last reset. */
    public long getRepairs() {
        return repairs;
    }

    /** Times the empty-hand guard took the hand back since the last reset. */
    public long getEmptyHandRecoveries() {
        return emptyHandRecoveries;
    }

    /** Plan produced by the last pass, for diagnostics. */
    public EquipmentPlan getLastPlan() {
        return lastPlan;
    }
}
