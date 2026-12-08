package com.frameflags.unstablepvppractice.primebot.loot;

import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySlot;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptorExtractor;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.navigation.NavCell;
import com.frameflags.unstablepvppractice.primebot.navigation.NavigationController;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EntityObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;

import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Executes the loot plan against a live server.
 *
 * <p>The bridge only translates. Ranking and hysteresis belong to
 * {@link LootSolver}; this class scans the perception snapshot into candidates,
 * resolves each one to an {@code ItemEntity} for the facts the snapshot does not
 * carry (pickup delay, stack components), and writes movement.
 *
 * <p>Runs after {@code navigation.tick} and before actuation, so it can override
 * the navigation controller's stop when the bot is close enough to walk the last
 * blocks. The manual navigation goal is written only when the target cell
 * changes: {@code setManualGoal} calls {@code clearRoute()}, and rewriting it
 * every tick would replan the path every tick.
 *
 * <p>Pickup itself is vanilla collision handling - the controller never inserts
 * into the inventory and never moves the item entity.
 */
public final class LootController {

    /** Descriptor work per tick is bounded here, not in the solver. */
    public static final int MAX_CANDIDATES = 8;
    /**
     * Pathfinding stops at a cell corner: {@code NavigationController.GOAL_RADIUS}
     * is 1.5 from it, and the item can sit up to 0.9 from that corner. A narrower
     * band leaves a dead zone where navigation has already declared arrival and
     * the controller still thinks it is far, so the bot re-plans the same cell
     * forever. 3.5 covers 1.5 + 0.9 + one block of vertical slack, with margin.
     */
    public static final double APPROACH_RADIUS = 3.5;
    /** Anything with a capability is worth the walk. */
    public static final double USEFUL_VALUE = 1.0;
    /** Filler is collected only when it is all that is left. */
    public static final double FILLER_VALUE = 0.25;

    private final LootSolver solver = new LootSolver();
    private final ItemDescriptorExtractor descriptors = ItemDescriptorExtractor.defaults();

    private LootPlan plan = LootPlan.NONE;
    private boolean ownsGoal;
    private int selections;
    private int targetsGone;

    /**
     * One loot pass for this bot.
     *
     * @param self        live player entity
     * @param state       this tick's perception snapshot (may be null)
     * @param inventory   this tick's inventory snapshot
     * @param decision    this tick's decision snapshot
     * @param navigation  the bot's navigation controller
     * @param actuator    the bot's actuator
     * @param maceEngaged true while the mace opener owns movement
     * @param gliding     true while the bot is elytra-gliding
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     DecisionSnapshot decision,
                     NavigationController navigation,
                     PrimeBotActuator actuator,
                     boolean maceEngaged,
                     boolean gliding) {
        if (self == null || self.isRemoved() || state == null || inventory == null
                || decision == null || navigation == null || actuator == null) {
            clear(navigation);
            return;
        }
        if (decision.winner() != GoalType.LOOT_ECONOMY || maceEngaged || gliding) {
            clear(navigation);
            return;
        }
        if (navigation.hasManualGoal() && !ownsGoal) {
            // A command owns the destination; looting must not fight it.
            plan = LootPlan.NONE;
            return;
        }

        LootPlan previous = plan;
        List<LootFacts.Candidate> candidates = collect(self, state);
        plan = solver.choose(new LootFacts(hasRoom(inventory), candidates), previous);
        if (previous.active() && !contains(candidates, previous.entityId())) {
            targetsGone++;
        }

        if (!plan.active()) {
            clearGoal(navigation);
            return;
        }
        if (plan.withinApproach(APPROACH_RADIUS)) {
            clearGoal(navigation);
            actuator.lookAt(self.getEyePos(), new Vec3d(plan.x(), plan.y(), plan.z()));
            actuator.move(1.0f, 0.0f);
            return;
        }

        NavCell cell = NavCell.containing(plan.x(), plan.y(), plan.z());
        if (!cell.equals(navigation.getManualGoal())) {
            navigation.setManualGoal(plan.x(), plan.y(), plan.z());
            ownsGoal = true;
            selections++;
        }
    }

    /** Current plan, {@link LootPlan#NONE} when not looting. */
    public LootPlan getPlan() {
        return plan;
    }

    /** Manual goals written since the last reset. */
    public int getSelections() {
        return selections;
    }

    /** Previously chosen targets that left the world before being reached. */
    public int getTargetsGone() {
        return targetsGone;
    }

    /** Drops the plan and any navigation goal this controller owns. */
    public void reset(NavigationController navigation) {
        plan = LootPlan.NONE;
        clearGoal(navigation);
        selections = 0;
        targetsGone = 0;
    }

    // ── Facts ───────────────────────────────────────────────────────────

    private List<LootFacts.Candidate> collect(ServerPlayerEntity self, WorldState state) {
        List<LootFacts.Candidate> candidates = new ArrayList<>();
        Vec3d feet = self.getPos();
        double radiusSq = LootSolver.MAX_RADIUS * LootSolver.MAX_RADIUS;

        for (EntityObservation observation : state.entities().values()) {
            if (!GoalContextFactory.isDroppedItem(observation.entityType())) continue;
            if (!observation.alive()) continue;
            if (observation.squaredDistance() > radiusSq) continue;

            Entity entity = self.getEntityWorld().getEntityById(observation.entityId());
            if (!(entity instanceof ItemEntity item) || item.isRemoved() || !item.isAlive()) {
                continue;
            }
            if (item.cannotPickup()) continue;
            ItemStack stack = item.getStack();
            if (stack == null || stack.isEmpty()) continue;

            double distance = feet.distanceTo(item.getPos());
            if (distance > LootSolver.MAX_RADIUS) continue;

            ItemDescriptor descriptor = descriptors.extract(stack, InventorySlot.main(0));
            double value = descriptor.capabilities().isEmpty() ? FILLER_VALUE : USEFUL_VALUE;
            candidates.add(new LootFacts.Candidate(observation.entityId(),
                    item.getX(), item.getY(), item.getZ(), distance, value));
        }

        candidates.sort(Comparator.comparingDouble(LootFacts.Candidate::distance));
        if (candidates.size() <= MAX_CANDIDATES) {
            return candidates;
        }
        return new ArrayList<>(candidates.subList(0, MAX_CANDIDATES));
    }

    /**
     * True when some main-inventory slot is empty. A full inventory can still
     * accept a stack that matches a partial one; that case is not modelled.
     */
    private static boolean hasRoom(InventorySnapshot inventory) {
        for (ItemDescriptor descriptor : inventory.mainInventory()) {
            if (descriptor.empty()) return true;
        }
        return false;
    }

    private static boolean contains(List<LootFacts.Candidate> candidates, int entityId) {
        for (LootFacts.Candidate candidate : candidates) {
            if (candidate.entityId() == entityId) return true;
        }
        return false;
    }

    // ── Goal ownership ──────────────────────────────────────────────────

    private void clear(NavigationController navigation) {
        plan = LootPlan.NONE;
        clearGoal(navigation);
    }

    private void clearGoal(NavigationController navigation) {
        if (ownsGoal && navigation != null) {
            navigation.clearManualGoal();
        }
        ownsGoal = false;
    }
}
