package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.MovementIntent;
import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

import net.minecraft.entity.Entity;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Per-bot ranged execution controller: the bridge between the decision
 * engine's {@code RANGED_SUPPRESSION} goal and the actuation layer.
 *
 * <p>Each tick it resolves the same hostile target the decision engine scored
 * against, finds a bow or crossbow in the hotbar, reads the live use state,
 * solves the ballistic aim, and applies the pure {@link RangedSolver} plan:
 * draw, hold, release, fire, or abort.
 *
 * <p>Engagement rule: the controller only acts while the decision winner is
 * {@link GoalType#RANGED_SUPPRESSION} and no melee/mace controller owns
 * movement. On disengage it aborts a draw with {@code clearActiveItem()} so a
 * goal change never fires a stray arrow.
 *
 * <p>All writes go through the actuator. The controller never touches entity
 * state directly.
 */
public final class RangedController {

    private static final int MAX_TRACE_LINES = 64;

    private final RangedHumanizer humanizer;
    private boolean engaged;
    private boolean wasEngaged;

    // ── Diagnostics ─────────────────────────────────────────────────────

    private long shots;
    private long draws;
    private long cancels;
    private String lastTargetName = "";
    private RangedPlan lastPlan = RangedPlan.IDLE;
    private RangedTrajectory.Aim lastAim;
    private final ArrayDeque<String> trace = new ArrayDeque<>();

    public RangedController() {
        this(HumanizationSettings.PERFECT, 0L);
    }

    /**
     * @param humanization the bot profile's execution imperfection
     * @param seed         the bot's stable combat seed, so a rematch replays
     */
    public RangedController(HumanizationSettings humanization, long seed) {
        this.humanizer = new RangedHumanizer(humanization, seed);
    }

    /**
     * Executes the ranged pass for one bot for this tick.
     *
     * @param self         the bot's live player entity
     * @param state        this tick's perception snapshot
     * @param selfTeam     the bot's scoreboard team name ({@code ""} for none)
     * @param decision     this tick's decision snapshot
     * @param actuator     the bot's actuator
     * @param meleeEngaged another combat controller already owns movement
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean meleeEngaged) {
        if (self == null || self.isRemoved() || state == null
                || decision == null || actuator == null) {
            disengage(actuator, false);
            return;
        }
        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        if (winner != GoalType.RANGED_SUPPRESSION || meleeEngaged) {
            disengage(actuator, meleeEngaged);
            return;
        }

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null
                ? null
                : self.getEntityWorld().getEntityById(targetObs.entityId());
        if (target == null || target.isRemoved() || !target.isAlive()) {
            disengage(actuator, false);
            return;
        }

        int slot = findRangedSlot(self);
        if (slot < 0) {
            disengage(actuator, false);
            return;
        }
        if (self.getInventory().selectedSlot != slot) {
            // The use has to start from the selected slot, and the item in hand
            // only changes after the action queue drains. Switch first, act next tick.
            disengage(actuator, false);
            actuator.holdInHand(slot, self.getInventory().selectedSlot);
            return;
        }

        ItemStack held = self.getMainHandStack();
        RangedWeapon weapon = weaponOf(held);
        if (weapon == RangedWeapon.NONE) {
            disengage(actuator, false);
            return;
        }

        boolean charged = weapon == RangedWeapon.CROSSBOW && CrossbowItem.isCharged(held);
        boolean hasAmmo = charged || countArrows(self) > 0;
        boolean usingRanged = self.isUsingItem()
                && self.getActiveHand() == Hand.MAIN_HAND
                && (held.getItem() instanceof BowItem || held.getItem() instanceof CrossbowItem);
        int useTicks = usingRanged ? self.getItemUseTime() : 0;
        int pullTicks = weapon == RangedWeapon.CROSSBOW ? CrossbowItem.getPullTime(held, self) : 0;

        Vec3d eyePos = self.getEyePos();
        Vec3d targetPos = target.getPos();
        Vec3d center = targetPos.add(0.0, target.getHeight() * 0.5, 0.0);
        double distance = eyePos.distanceTo(center);

        Vec3d velocity = target.getVelocity();
        double speed = weapon == RangedWeapon.CROSSBOW
                ? RangedRhythm.CROSSBOW_SPEED
                : RangedRhythm.ARROW_SPEED;
        humanizer.observeTarget(target.getId());
        RangedTrajectory.Aim aim = humanizer.aim(RangedTrajectory.aimAt(
                new RangedTrajectory.Vec3(eyePos.x, eyePos.y, eyePos.z),
                new RangedTrajectory.Vec3(targetPos.x, targetPos.y, targetPos.z),
                target.getHeight(),
                new RangedTrajectory.Vec3(velocity.x, velocity.y, velocity.z),
                speed));

        RangedTrajectory.Vec3 shot = RangedTrajectory.direction(aim.yaw(), aim.pitch());
        double aimDot = self.getRotationVec(1.0f)
                .dotProduct(new Vec3d(shot.x(), shot.y(), shot.z()));

        RangedFacts facts = new RangedFacts(
                true, distance, weapon, hasAmmo, usingRanged, useTicks, pullTicks, charged, aimDot);
        RangedPlan plan = RangedSolver.solve(facts);

        lastPlan = plan;
        lastAim = aim;
        lastTargetName = targetObs.username();
        recordTrace(distance, weapon, facts, plan);

        actuator.rotateTo(aim.yaw(), aim.pitch());
        actuator.setMovementIntent(new MovementIntent(plan.forward(), 0.0f, false, false, false));

        if (plan.clearUse()) {
            actuator.clearActiveItem();
            cancels++;
        }
        if (plan.draw()) {
            actuator.useItem(Hand.MAIN_HAND);
            draws++;
        }
        if (plan.release() && actuator.releaseUseItem()) {
            humanizer.onShot();
            if (weapon == RangedWeapon.BOW) shots++;
        }
        if (plan.fire() && actuator.useItem(Hand.MAIN_HAND)) {
            humanizer.onShot();
            shots++;
        }

        engaged = true;
        wasEngaged = true;
    }

    /**
     * Finds the best ranged slot: a loaded crossbow first, then any crossbow,
     * then a bow. Scans all 36 slots; a backpack hit is staged by the caller.
     */
    private static int findRangedSlot(ServerPlayerEntity self) {
        int crossbow = -1;
        int bow = -1;
        for (int slot = 0; slot < InventorySnapshot.MAIN_SIZE; slot++) {
            ItemStack stack = self.getInventory().getStack(slot);
            if (stack.getItem() instanceof CrossbowItem) {
                if (CrossbowItem.isCharged(stack)) return slot;
                if (crossbow < 0) crossbow = slot;
            } else if (stack.getItem() instanceof BowItem && bow < 0) {
                bow = slot;
            }
        }
        return crossbow >= 0 ? crossbow : bow;
    }

    private static RangedWeapon weaponOf(ItemStack stack) {
        if (stack.getItem() instanceof BowItem) return RangedWeapon.BOW;
        if (stack.getItem() instanceof CrossbowItem) return RangedWeapon.CROSSBOW;
        return RangedWeapon.NONE;
    }

    /**
     * Arrows the bot can actually nock right now. The inventory-wide
     * {@code RANGED_AMMO} capability also counts a charged offhand crossbow,
     * which is enough to score the goal but cannot feed a bow.
     */
    private static int countArrows(ServerPlayerEntity self) {
        int total = 0;
        for (ItemStack stack : self.getInventory().main) {
            if (stack.isIn(ItemTags.ARROWS)) total += stack.getCount();
        }
        ItemStack offhand = self.getOffHandStack();
        if (offhand.isIn(ItemTags.ARROWS)) total += offhand.getCount();
        return total;
    }

    private void recordTrace(double distance, RangedWeapon weapon, RangedFacts facts, RangedPlan plan) {
        trace.addLast(String.format(
                "dist=%.2f wpn=%s use=%d/%d ammo=%d chg=%d dot=%.3f draw=%d rel=%d fire=%d fwd=%.1f",
                distance, weapon, facts.useTicks(),
                weapon == RangedWeapon.CROSSBOW ? facts.pullTicks() : RangedRhythm.BOW_DRAW_TICKS,
                facts.hasAmmo() ? 1 : 0, facts.charged() ? 1 : 0, facts.aimDot(),
                plan.draw() ? 1 : 0, plan.release() ? 1 : 0, plan.fire() ? 1 : 0, plan.forward()));
        while (trace.size() > MAX_TRACE_LINES) {
            trace.removeFirst();
        }
    }

    private void disengage(PrimeBotActuator actuator, boolean movementOwnedElsewhere) {
        engaged = false;
        humanizer.clearTarget();
        if (wasEngaged && actuator != null) {
            actuator.clearActiveItem();
            if (!movementOwnedElsewhere) {
                actuator.stopMoving();
            }
            cancels++;
        }
        wasEngaged = false;
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public boolean isEngaged() {
        return engaged;
    }

    public long getShots() {
        return shots;
    }

    public long getDraws() {
        return draws;
    }

    public long getCancels() {
        return cancels;
    }

    public String getLastTargetName() {
        return lastTargetName;
    }

    public RangedPlan getLastPlan() {
        return lastPlan;
    }

    public RangedTrajectory.Aim getLastAim() {
        return lastAim;
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    /** Drops per-life state and counters; call on destroy and respawn. */
    public void reset() {
        humanizer.reset();
        engaged = false;
        wasEngaged = false;
        shots = 0;
        draws = 0;
        cancels = 0;
        lastTargetName = "";
        lastPlan = RangedPlan.IDLE;
        lastAim = null;
        trace.clear();
    }
}
