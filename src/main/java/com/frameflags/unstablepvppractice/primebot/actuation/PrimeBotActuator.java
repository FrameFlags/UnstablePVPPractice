package com.frameflags.unstablepvppractice.primebot.actuation;

import com.frameflags.unstablepvppractice.primebot.recording.CombatAction;
import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.Objects;

/**
 * Master Actuator facade for a PrimeBot player.
 *
 * <p>Coordinates continuous movement intent, smooth rotation tracking, and one-shot action execution.
 * Provides the public low-level control API used by higher-level AI subsystems in future phases.
 *
 * <p>Does NOT implement any decision logic, tactical reasoning, or physics manipulation.
 * Applies inputs to the {@link ServerPlayerEntity} during {@code START_SERVER_TICK}, allowing
 * Minecraft's engine to exclusively own player physics and simulation.
 */
public final class PrimeBotActuator {

    private final String botName;
    private final MovementInputState movementState = new MovementInputState();
    private final RotationActuator rotationActuator = new RotationActuator();
    private final ActionQueue actionQueue = new ActionQueue();

    public PrimeBotActuator(String botName) {
        this.botName = Objects.requireNonNull(botName, "botName");
    }

    // ── Continuous Movement Controls ────────────────────────────────────

    public void setMovementIntent(MovementIntent intent) {
        movementState.setIntent(intent);
    }

    public void move(float forward, float strafe) {
        MovementIntent current = movementState.getIntent();
        movementState.setIntent(new MovementIntent(forward, strafe, current.sprint(), current.sneak(), current.jump()));
    }

    public void stopMoving() {
        MovementIntent current = movementState.getIntent();
        movementState.setIntent(new MovementIntent(0.0f, 0.0f, false, current.sneak(), false));
    }

    public void setSprinting(boolean sprint) {
        movementState.setIntent(movementState.getIntent().withSprint(sprint));
    }

    public void setSneaking(boolean sneak) {
        movementState.setIntent(movementState.getIntent().withSneak(sneak));
    }

    public void requestJump() {
        movementState.requestJump();
    }

    /** Drops a jump queued earlier in this tick by another controller. */
    public void cancelJump() {
        movementState.cancelJump();
    }

    /**
     * Requests a one-tick dive. Only meaningful while touching water; it
     * suppresses the forced float jump so the bot can submerge.
     */
    public void requestDescend() {
        movementState.requestDescend();
    }

    public MovementIntent getMovementIntent() {
        return movementState.getIntent();
    }

    // ── Rotation Controls ───────────────────────────────────────────────

    public void rotateTo(float yaw, float pitch) {
        rotationActuator.setTarget(yaw, pitch);
    }

    public void snapTo(float yaw, float pitch) {
        rotationActuator.snapTo(yaw, pitch);
    }

    public void lookAt(Vec3d eyePos, Vec3d targetPos) {
        rotationActuator.setTargetLookAt(eyePos, targetPos);
    }

    public void snapLookAt(Vec3d eyePos, Vec3d targetPos) {
        rotationActuator.snapLookAt(eyePos, targetPos);
    }

    public void setRotationConstraints(RotationConstraints constraints) {
        rotationActuator.setConstraints(constraints);
    }

    public RotationActuator getRotation() {
        return rotationActuator;
    }

    // ── One-Shot Actions ────────────────────────────────────────────────

    /**
     * Queues a melee swing unless a hotbar swap is already pending.
     *
     * <p>Vanilla derives attack charge from ticks since the last attack, not
     * from the held item, so a full-charge swing measured on a sword would
     * land with the axe after a queued swap. Refusing the swing lets the
     * caller re-evaluate next tick with the new hand; controllers that gate on
     * the returned flag see the refusal.
     */
    public boolean attack(Entity target) {
        if (actionQueue.hasPendingSlotSelection()) {
            return false;
        }
        return actionQueue.enqueue(new BotAction.Attack(target));
    }

    /**
     * Queues a melee swing that is allowed to drain behind this tick's own
     * hotbar staging. {@link ActionQueue#drainAndExecute} runs FIFO, so a
     * swing enqueued after the caller's own select drains after it and lands
     * in the same hand the caller intended, whatever an earlier controller
     * (defense's eat reselect, hazard's crystal swap) queued before it. The
     * stale-hand guard in {@link #attack(Entity)} exists for callers that did
     * not pick the hand this tick; this path is for the ones that just did.
     */
    public boolean attackAfterOwnSelection(Entity target) {
        return actionQueue.enqueue(new BotAction.Attack(target));
    }

    /**
     * Queues a hotbar change and a swing that drains behind it in the same tick.
     *
     * <p>This is the actuator form of attribute swapping: the swing's charge
     * was built while the old item was held, and vanilla resolves that charge
     * against the item selected by the time the queued swing executes. The
     * ordinary {@link #attack(Entity)} keeps refusing a pending selection, so
     * only callers that deliberately opt in can collapse the two writes. The
     * slot must be a hotbar index and the target must be live.
     */
    public boolean attackAfterSwappingTo(int slot, Entity target) {
        if (slot < 0 || slot > 8 || target == null || target.isRemoved()) return false;
        if (!actionQueue.enqueue(new BotAction.SelectHotbarSlot(slot))) return false;
        return actionQueue.enqueue(new BotAction.Attack(target));
    }

    /**
     * Queues the punch for the crystal this tick's placement made.
     *
     * <p>Bypasses {@link #attack(Entity)}'s stale-hand guard on purpose: the
     * placement has just staged the hand the swing is meant to land with, and
     * the target entity only exists once that placement has executed.
     */
    public boolean attackCrystal(BlockPos base) {
        return actionQueue.enqueue(new BotAction.AttackCrystal(base));
    }

    public boolean useItem(Hand hand) {
        return actionQueue.enqueue(new BotAction.UseItem(hand));
    }

    /**
     * Uses an item that re-raycasts from the entity look inside its use
     * handler (buckets), pinning the look the planner aimed with. Without
     * this, a controller that aims after the planner runs moves the ray and
     * the bucket empties at nothing.
     */
    public boolean useItemAt(Hand hand, float yaw, float pitch) {
        return actionQueue.enqueue(new BotAction.UseItemAt(hand, yaw, pitch));
    }

    public boolean interactEntity(Entity target, Hand hand) {
        return actionQueue.enqueue(new BotAction.InteractEntity(target, hand));
    }

    public boolean interactBlock(Hand hand, BlockHitResult hitResult) {
        return actionQueue.enqueue(new BotAction.InteractBlock(hand, hitResult));
    }

    public boolean selectHotbarSlot(int slot) {
        return actionQueue.enqueue(new BotAction.SelectHotbarSlot(slot));
    }

    public boolean swingHand(Hand hand) {
        return actionQueue.enqueue(new BotAction.SwingHand(hand));
    }

    /** Deploys the equipped glider if vanilla's glide gate allows it. */
    public boolean startGliding() {
        return actionQueue.enqueue(new BotAction.StartGliding());
    }

    /** Ends an active glide. */
    public boolean stopGliding() {
        return actionQueue.enqueue(new BotAction.StopGliding());
    }

    /** Swaps the chest slot with a hotbar slot (elytra equip/unequip). */
    public boolean swapChestWithHotbar(int slot) {
        return actionQueue.enqueue(new BotAction.SwapChestWithHotbar(slot));
    }

    /** Swaps a hotbar slot with the offhand (totem pre-arm). */
    public boolean swapOffhandWithSlot(int slot) {
        return actionQueue.enqueue(new BotAction.SwapOffhandWithSlot(slot));
    }

    /**
     * Queues a swap of two main-inventory slots: {@code inventorySlot} lands in
     * {@code hotbarSlot} and the hotbar stack takes its place.
     */
    public boolean swapInventoryWithHotbarSlot(int inventorySlot, int hotbarSlot) {
        return actionQueue.enqueue(new BotAction.SwapInventoryWithHotbarSlot(inventorySlot, hotbarSlot));
    }

    /**
     * Holds a main-inventory slot in the main hand. Backpack slots (9-35) are
     * staged into {@code stagingHotbarSlot} - normally the selected cell - so
     * the item used next in the same drain comes from the hand: a real player
     * drags the item onto the quick bar rather than swapping the whole bar.
     * Hotbar slots are simply selected.
     */
    public void holdInHand(int slot, int stagingHotbarSlot) {
        if (slot >= 9) {
            actionQueue.enqueue(new BotAction.SwapInventoryWithHotbarSlot(slot, stagingHotbarSlot));
            actionQueue.enqueue(new BotAction.SelectHotbarSlot(stagingHotbarSlot));
            return;
        }
        actionQueue.enqueue(new BotAction.SelectHotbarSlot(slot));
    }

    /** Swaps a main-inventory stack onto an armor slot (feet, legs, chest, head). */
    public boolean equipArmor(int sourceIndex, EquipmentSlot target) {
        return actionQueue.enqueue(new BotAction.EquipArmor(sourceIndex, target));
    }

    /**
     * Cancels the current item use (lower a shield, abort eating) without
     * running the item's release path.
     */
    public boolean clearActiveItem() {
        return actionQueue.enqueue(new BotAction.ClearActiveItem());
    }

    /**
     * Ends the current item use through the release path. This is what fires a
     * drawn bow; {@link #clearActiveItem()} aborts without firing.
     */
    public boolean releaseUseItem() {
        return actionQueue.enqueue(new BotAction.ReleaseUseItem());
    }

    public ActionQueue getActionQueue() {
        return actionQueue;
    }

    /**
     * True when this tick's queue will lower a shield or abort an item use.
     * The manager uses it to apply those before any other bot's swing.
     */
    public boolean hasPendingClearActiveItem() {
        return actionQueue.hasClearActiveItem();
    }

    // ── Per-Tick Actuation Application ──────────────────────────────────

    /**
     * Executes the actuation pass for this bot:
     * <ol>
     *   <li>Advances and applies rotation.</li>
     *   <li>Applies continuous movement inputs (speeds, jumping flag, sprint, sneak).</li>
     *   <li>Drains and executes all queued one-shot actions.</li>
     * </ol>
     *
     * <p>Must be invoked on the server thread during {@code START_SERVER_TICK}
     * before the world's entities tick.
     *
     * @param player the player entity to update
     */
    public void apply(ServerPlayerEntity player) {
        if (player == null || player.isRemoved()) return;

        // 1. Rotation pass
        rotationActuator.applyTo(player);

        // 2. Movement pass (sets speed multipliers, jumping, sneaking, sprinting, PlayerInput)
        movementState.applyTo(player);

        // 3. Actions pass (executes one-shot queue)
        int pendingBeforeDrain = actionQueue.size();
        if (RecordingService.isRecordingBots(player)) {
            // The sample labels what this tick actually executed, so a refused or
            // throwing action never appears in the dataset.
            CombatAction.Builder recorded = new CombatAction.Builder();
            actionQueue.drainAndExecute(player, action -> accumulate(recorded, action));
            // 1.21.1 has no PlayerInput record; derive flags from movement state
            MovementIntent mi = movementState.getIntent();
            RecordingService.noteBotTick(player, recorded.build(
                    mi.forward() > 1e-4f, mi.forward() < -1e-4f,
                    mi.strafe() > 1e-4f, mi.strafe() < -1e-4f,
                    mi.jump(), mi.sneak(), mi.sprint()));
        } else {
            actionQueue.drainAndExecute(player);
        }

        // 4. Telemetry
        ActuatorDiagnostics.logIfDebug(botName, movementState.getIntent(), rotationActuator, pendingBeforeDrain);
    }

    /** Maps one drained action onto the recorder's action vocabulary. */
    private static void accumulate(CombatAction.Builder builder, BotAction action) {
        if (action instanceof BotAction.Attack
                || action instanceof BotAction.AttackCrystal) {
            builder.attack();
        } else if (action instanceof BotAction.UseItem
                || action instanceof BotAction.UseItemAt
                || action instanceof BotAction.InteractEntity
                || action instanceof BotAction.InteractBlock) {
            builder.use();
        } else if (action instanceof BotAction.ReleaseUseItem) {
            builder.release();
        } else if (action instanceof BotAction.ClearActiveItem) {
            builder.clearUse();
        } else if (action instanceof BotAction.SwingHand) {
            builder.swing();
        } else if (action instanceof BotAction.SelectHotbarSlot select) {
            builder.hotbarSlot(select.slot());
        } else if (action instanceof BotAction.SwapChestWithHotbar swap) {
            builder.inventory().hotbarSlot(swap.slot());
        } else if (action instanceof BotAction.SwapOffhandWithSlot swap) {
            // The v2 action bitfield has room for a hotbar slot only. A totem
            // pulled out of the backpack is still a recorded inventory change,
            // just without a selected-slot value.
            builder.inventory();
            if (swap.slot() <= 8) {
                builder.hotbarSlot(swap.slot());
            }
        } else if (action instanceof BotAction.SwapInventoryWithHotbarSlot swap) {
            // The staged item lands in the hotbar cell the caller selected, so
            // the following SelectHotbarSlot records the same slot again.
            builder.inventory().hotbarSlot(swap.hotbarSlot());
        } else if (action instanceof BotAction.EquipArmor) {
            builder.inventory();
        } else if (action instanceof BotAction.StartGliding
                || action instanceof BotAction.StopGliding) {
            builder.glide();
        }
    }

    /**
     * Resets all inputs, clears the action queue, and restores instant rotation
     * constraints (e.g. on death, respawn, or pause).
     */
    public void reset() {
        movementState.reset();
        actionQueue.clear();
        rotationActuator.setConstraints(RotationConstraints.INSTANT);
    }
}
