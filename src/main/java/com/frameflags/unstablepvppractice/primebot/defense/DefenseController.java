package com.frameflags.unstablepvppractice.primebot.defense;

import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.capability.GenericComponentCapabilityProvider;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.decision.ActionIntent;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.equipment.EquipmentSolver;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EnvironmentObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ThrowablePotionItem;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Per-bot defensive execution controller: the bridge between the decision
 * engine's intents and the pure {@code defense} solvers.
 *
 * <p>One pass per tick, between the decision and the melee pass:
 *
 * <ul>
 *   <li>{@code MELEE_APPROACH} — predictive shield: the enemy's attack charge
 *       is fed through {@link EnemyChargeTracker} so the guard comes up before
 *       the swing lands, and the axe rule drops it before a shield-breaking
 *       hit arrives,</li>
 *   <li>{@code SHIELD_BREAK} — counter-turtle: {@link ShieldBreakSequence}
 *       walks the ae swap, the guard window and the sword swap back,</li>
 *   <li>{@code CLUTCH} — water bucket: place the source on the way down, land
 *       in it, then fish it back up,</li>
 *   <li>{@code CONSUME} — tactical consumables: eat or abort when the enemy
 *       closes in; the splash heal is thrown every tick when cornered, without
 *       waiting for this intent,</li>
 *   <li>every tick — totem pre-arm: keep a death-protection item in the empty
 *       offhand so vanilla's save can actually find it,</li>
 *   <li>every tick — mace dive: an enemy falling onto the bot raises the
 *       guard before impact, and the latch holds it through the impact tick
 *       even when the attacker already shows the follow-up weapon,</li>
 *   <li>every tick — cornered splash: at critical health with a healing-family
 *       splash anywhere in the pack and the enemy within throw range, throw it
 *       at the feet, staging backpack stock onto the quick bar first,</li>
 * </ul>
 *
 * <p>The controller only queues actuation actions; the actuator applies them
 * before vanilla physics runs. Rotation is snapped for bucket placement and
 * self-splashes because both read the look vector at use time.
 */
public final class DefenseController {

    private static final int HOTBAR_SIZE = 9;
    private static final int INVENTORY_SIZE = 36;
    private static final int TRACE_LIMIT = 160;
    /** Bucket reach (4.5) rounded up, so "no ground" lands outside reach. */
    private static final int CLUTCH_PROBE_DEPTH = 5;

    private final ShieldLatch shieldLatch = new ShieldLatch();
    private final EnemyChargeTracker chargeTracker = new EnemyChargeTracker();
    private final ShieldBreakSequence breakSequence = new ShieldBreakSequence();
    private final ClutchLatch clutchLatch = new ClutchLatch();

    private int consumeCooldownTicks;
    private boolean wasUsingConsumable;
    /** The guard is being raised from the offhand, so the mainhand stays free. */
    private boolean shieldInOffhand;

    // ── Diagnostics ─────────────────────────────────────────────────────

    private long shieldRaises;
    private long shieldLowers;
    private long axeLowers;
    private long breakStarts;
    private long waterPlacements;
    private long waterPickups;
    private long eats;
    private long splashes;
    /** Buff splashes only matter while an opponent is close. */
    private static final double BUFF_THREAT_RANGE = 16.0;
    private long totemSwaps;
    private float lastPredictedCharge;
    private ShieldPlan lastShieldPlan = ShieldPlan.NONE;
    private ClutchPlan lastClutchPlan = ClutchPlan.NONE;
    private ConsumePlan lastConsumePlan = ConsumePlan.NONE;
    private TotemPlan lastTotemPlan = TotemPlan.NONE;

    private final ArrayDeque<String> trace = new ArrayDeque<>();

    /**
     * Runs one defensive pass.
     *
     * @param self      the bot's live player entity
     * @param state     this tick's perception snapshot
     * @param inventory this tick's inventory snapshot
     * @param selfTeam  the bot's scoreboard team name ({@code ""} for none)
     * @param decision  this tick's decision snapshot
     * @param actuator  the bot's actuator
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator) {
        if (self == null || self.isRemoved()
                || state == null || inventory == null || decision == null || actuator == null) {
            reset();
            return;
        }

        ActionIntent intent = decision.isEmpty() ? ActionIntent.IDLE : decision.plan().intent();

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null ? null : self.getEntityWorld().getEntityById(targetObs.entityId());
        boolean targetValid = target != null && !target.isRemoved() && target.isAlive();

        float predictedCharge = 0.0f;
        boolean enemySwung = false;
        if (targetValid && target instanceof ServerPlayerEntity enemy) {
            chargeTracker.observe(enemy.getId(), enemy.getAttackCooldownProgress(0.5f));
            predictedCharge = chargeTracker.predicted(DefenseRhythm.PREDICT_LEAD_TICKS);
            enemySwung = chargeTracker.swung();
        } else {
            chargeTracker.reset();
        }

        tickConsumeBookkeeping(self);

        // A live bite or drink owns the mainhand: any slot selection cancels
        // the use on the next entity tick. Only the consume pass may end it
        // (ABORT), so the shield-break swap has to wait as well.
        boolean consuming = isUsingConsumable(self);

        int selectedSlot = self.getInventory().selectedSlot;
        int axeSlot = bestMeleeSlot(inventory, true);
        int smashSlot = EquipmentSolver.bestSmashSlot(inventory);
        // Stun-slam finish: after the axe disables the shield, the sequence
        // swaps to the smash weapon (mace) rather than back to a sword, so the
        // follow-through smite lands with the full-fall bonus.
        int swordSlot = smashSlot >= 0 ? smashSlot : bestMeleeSlot(inventory, false);
        boolean targetBlocking = targetValid && targetObs.blocking();
        ShieldBreakSequence.Phase phaseBefore = breakSequence.getPhase();
        ShieldBreakSequence.Step step = breakSequence.update(
                intent == ActionIntent.SHIELD_BREAK, targetValid, targetBlocking,
                selectedSlot, axeSlot, swordSlot);
        if (phaseBefore == ShieldBreakSequence.Phase.IDLE
                && step.phase() == ShieldBreakSequence.Phase.SWAP_TO_AXE) {
            breakStarts++;
        }
        if (step.selects() && !consuming) {
            actuator.holdInHand(step.selectSlot(), selectedSlot);
        }

        double threatDistance = targetValid
                ? self.getEyePos().distanceTo(target.getPos())
                : Double.MAX_VALUE;

        boolean diveDescending = maceDiveDescending(self, targetValid, targetObs);
        boolean diveDetected = incomingMaceDive(self, targetValid, targetObs);
        // A long drop can end with no smash weapon in the attacker's hand: the
        // mace was swapped out on the way down. A fast, high, close fall is its
        // own warning, so the guard comes up before impact instead of never.
        boolean hiddenSmashDive = diveDescending
                && targetValid
                && targetObs.base().estimatedVelocity().y <= DefenseRhythm.HIDDEN_SMASH_FALL_SPEED;
        // The latch covers the impact tick: the attacker often shows the
        // follow-up sword there and the geometry check no longer fires.
        boolean guardForDive = diveDetected || hiddenSmashDive || shieldLatch.diveHeld();

        // The clutch pass runs every tick, not just under the CLUTCH intent: the fall
        // distance resets the moment the bot hits the water, so by the time it lands the
        // emergency is over — the spent bucket still has to be fished back up.
        tickClutch(self, state, actuator, intent == ActionIntent.CLUTCH);

        // The cornered splash runs every tick like the totem pre-arm: at
        // point-blank the CONSUME intent never wins, so gating it behind the
        // intent meant the healing pot never left the bar. Only the eating
        // half still needs the intent, because it is a commitment.
        tickConsume(self, actuator, threatDistance, intent == ActionIntent.CONSUME);
        // The consume pass owns the mainhand from the tick it queues the apple
        // until the bite ends, not just while the engine reports the use: a
        // shield selection on the same tick would cancel the use as it starts.
        boolean consumeOwnsHand = consuming
                || lastConsumePlan.eats() || lastConsumePlan.splashes();

        // Runs every tick: a totem is useful the instant it is in the offhand,
        // and the swap is cheap enough that waiting for a specific intent only
        // widens the window where a lethal hit finds an empty hand.
        tickTotem(self, inventory, actuator);

        // An imminent dive beats the intent. No other goal has an answer that
        // lands before impact, and two of them actively put the guard down:
        // SHIELD_BREAK swaps to the axe, CONSUME/SUSTAIN eat. The axe rule
        // still wins because it is evaluated inside the solver. A bite in
        // progress outranks the shield: the consume solver has already chosen
        // to keep it, and swapping the slot discounts the whole windup.
        if (consumeOwnsHand) {
            // Keep the latch state but leave the mainhand alone.
        } else if (guardForDive) {
            tickShield(self, inventory, actuator, targetValid, targetObs,
                    threatDistance, predictedCharge, enemySwung,
                    diveDetected || hiddenSmashDive, diveDescending);
        } else {
            switch (intent) {
                case MELEE_APPROACH -> tickShield(self, inventory, actuator, targetValid, targetObs,
                        threatDistance, predictedCharge, enemySwung, false, false);
                case SHIELD_BREAK -> {
                    // A mainhand guard occupies the axe hand, so it has to come
                    // down. An offhand guard does not: keep blocking and swing the
                    // axe from the mainhand. Dropping the offhand guard here also
                    // clears the target's blocking flag on the next perception
                    // pass, which hands the decision back to MELEE_ENGAGE before
                    // the axe ever swings.
                    if (!shieldInOffhand) {
                        if (self.isBlocking()) {
                            actuator.clearActiveItem();
                        }
                        shieldLatch.reset();
                        lastShieldPlan = ShieldPlan.NONE;
                    }
                }
                case CLUTCH -> endGuard(self, inventory, actuator,
                        firstSlotWith(inventory, ItemCapability.DEFENSE_BLOCK));
                case CONSUME -> endGuard(self, inventory, actuator,
                        firstSlotWith(inventory, ItemCapability.DEFENSE_BLOCK));
                default -> endGuard(self, inventory, actuator,
                        firstSlotWith(inventory, ItemCapability.DEFENSE_BLOCK));
            }
        }

        recordTrace(intent, targetObs, threatDistance, predictedCharge, enemySwung);
    }

    // ── Shield ──────────────────────────────────────────────────────────

    /**
     * An enemy falling onto the bot with a smash weapon. The charge gate is
     * useless here: starting the dive zeroes attack charge, and the whole
     * descent lasts a handful of ticks, so the only signal left is geometry.
     */
    private static boolean incomingMaceDive(ServerPlayerEntity self,
                                            boolean targetValid,
                                            PlayerObservation targetObs) {
        return targetValid
                && GenericComponentCapabilityProvider.smashes(targetObs.mainHandItem())
                && maceDiveDescending(self, targetValid, targetObs);
    }

    /**
     * The dive geometry without the weapon gate. The attacker often swaps to
     * the follow-up sword several ticks before landing, so this is what keeps
     * an already-raised guard alive across that swap.
     */
    private static boolean maceDiveDescending(ServerPlayerEntity self,
                                              boolean targetValid,
                                              PlayerObservation targetObs) {
        return targetValid
                && self.isOnGround()
                && targetObs.base().estimatedVelocity().y <= DefenseRhythm.MACE_DIVE_FALL_SPEED
                && targetObs.base().relativePos().y >= DefenseRhythm.MACE_DIVE_MIN_HEIGHT
                && targetObs.base().horizontalDistance() <= DefenseRhythm.MACE_DIVE_RANGE;
    }

    private void tickShield(ServerPlayerEntity self,
                            InventorySnapshot inventory,
                            PrimeBotActuator actuator,
                            boolean targetValid,
                            PlayerObservation targetObs,
                            double distance,
                            float predictedCharge,
                            boolean enemySwung,
                            boolean incomingMaceDive,
                            boolean diveDescending) {
        // Imported kits keep the shield in the offhand: the mainhand must stay
        // on the weapon, so the guard is raised there instead of via a swap.
        // An offhand guard wins over a spare shield in the pack; staging the
        // spare would park it in the weapon hand and no swing could land.
        boolean offhandShield = EquipmentSolver.offhandBlocks(inventory);
        int shieldSlot = offhandShield
                ? -1
                : firstSlotWith(inventory, ItemCapability.DEFENSE_BLOCK);
        shieldInOffhand = offhandShield;
        boolean hasShield = shieldSlot >= 0 || offhandShield;
        ItemStack shieldStack = !hasShield ? ItemStack.EMPTY
                : offhandShield ? self.getOffHandStack()
                : self.getInventory().getStack(shieldSlot);
        boolean shieldUsable = hasShield && !self.getItemCooldownManager().isCoolingDown(shieldStack.getItem());

        boolean enemyThreat = false;
        boolean enemyBreaks = false;
        if (targetValid) {
            boolean approaching = targetObs.base().closingVelocity() >= DefenseRhythm.APPROACH_MIN_SPEED;
            boolean aimed = aimedAtSelf(self, targetObs);
            enemyThreat = predictedCharge >= DefenseRhythm.MIN_BLOCK_CHARGE
                    && distance <= DefenseRhythm.SHIELD_RANGE
                    && (approaching || aimed || distance <= DefenseRhythm.RUSH_RANGE);
            enemyBreaks = GenericComponentCapabilityProvider.disablesShields(targetObs.mainHandItem());
        }

        ShieldPlan plan = ShieldSolver.solve(new ShieldFacts(
                targetValid,
                hasShield,
                shieldUsable,
                self.isBlocking(),
                distance,
                predictedCharge,
                enemyThreat,
                enemyBreaks,
                enemySwung,
                incomingMaceDive,
                diveDescending), shieldLatch);
        lastShieldPlan = plan;

        switch (plan.action()) {
            case RAISE -> {
                if (!hasShield) return;
                if (offhandShield) {
                    actuator.useItem(Hand.OFF_HAND);
                    shieldRaises++;
                } else if (self.getInventory().selectedSlot != shieldSlot) {
                    actuator.holdInHand(shieldSlot, self.getInventory().selectedSlot);
                } else {
                    actuator.useItem(Hand.MAIN_HAND);
                    shieldRaises++;
                }
            }
            case KEEP -> {
                if (offhandShield) {
                    if (!self.isBlocking()) {
                        actuator.useItem(Hand.OFF_HAND);
                    }
                } else if (hasShield && self.getInventory().selectedSlot != shieldSlot) {
                    actuator.holdInHand(shieldSlot, self.getInventory().selectedSlot);
                } else if (!self.isBlocking()) {
                    actuator.useItem(Hand.MAIN_HAND);
                }
            }
            case LOWER -> {
                if (self.isBlocking()) {
                    actuator.clearActiveItem();
                }
                shieldLowers++;
                if (plan.axeIncoming()) {
                    axeLowers++;
                }
                restoreWeapon(self, inventory, actuator, shieldSlot);
            }
            case NONE -> {
                // NONE also covers the sustain window before a raise. Putting the
                // weapon back there hands away the slot the next tick's RAISE needs,
                // so the guard would swap in and out forever and never go up. Only a
                // real drop in threat (the latch clears the streak) disarms.
                if (hasShield && shieldLatch.getThreatStreak() <= 0
                        && self.getInventory().selectedSlot == shieldSlot) {
                    restoreWeapon(self, inventory, actuator, shieldSlot);
                }
            }
        }
    }

    /** Drops the guard (if any) and puts the weapon back in hand. */
    private void endGuard(ServerPlayerEntity self, InventorySnapshot inventory,
                          PrimeBotActuator actuator, int shieldSlot) {
        if (self.isBlocking()) {
            actuator.clearActiveItem();
        }
        shieldLatch.reset();
        // Clear the posture too: a stale KEEP would keep the equipment pass out
        // of the mainhand after the guard is already down.
        lastShieldPlan = ShieldPlan.NONE;
        shieldInOffhand = false;
        restoreWeapon(self, inventory, actuator, shieldSlot);
    }

    private static void restoreWeapon(ServerPlayerEntity self, InventorySnapshot inventory,
                                      PrimeBotActuator actuator, int shieldSlot) {
        // A clutch or consume pass may already have queued the bucket/apple
        // slot this tick. The queue has not drained yet, so the selected slot
        // still looks like the shield and this would queue a weapon selection
        // behind it; FIFO drain then makes the weapon win and the emergency
        // item never gets used. The pending selection is already the right one.
        if (actuator.getActionQueue().hasPendingSlotSelection()) {
            return;
        }
        if (shieldSlot < 0 || self.getInventory().selectedSlot != shieldSlot) {
            return;
        }
        int weapon = bestMeleeSlot(inventory, false);
        if (weapon < 0) {
            weapon = bestMeleeSlot(inventory, true);
        }
        if (weapon >= 0) {
            actuator.holdInHand(weapon, self.getInventory().selectedSlot);
        }
    }

    /**
     * True when the enemy's look direction points at the bot closely enough
     * that a swing would connect. Enemy-side, so it reads the live rotation.
     */
    private static boolean aimedAtSelf(ServerPlayerEntity self, PlayerObservation enemy) {
        Entity entity = self.getEntityWorld().getEntityById(enemy.entityId());
        if (!(entity instanceof LivingEntity living)) return false;
        Vec3d toSelf = self.getPos()
                .add(0.0, self.getHeight() * 0.5, 0.0)
                .subtract(living.getEyePos());
        if (toSelf.lengthSquared() < 1.0e-8) return true;
        return living.getRotationVec(1.0f).dotProduct(toSelf.normalize()) >= DefenseRhythm.AIMED_DOT;
    }

    // ── Clutch ──────────────────────────────────────────────────────────

    private void tickClutch(ServerPlayerEntity self, WorldState state,
                            PrimeBotActuator actuator, boolean intentClutch) {
        EnvironmentObservation environment = state.environment();
        int waterSlot = findItemSlot(self, Items.WATER_BUCKET);
        int emptySlot = findItemSlot(self, Items.BUCKET);
        boolean falling = !self.isOnGround() && self.getVelocity().y < 0.0;

        double groundDistance = environment == null ? 0.0 : environment.dropDistance();
        BlockPos ground = environment != null && environment.groundBlockPos() != null
                ? environment.groundBlockPos()
                : self.getBlockPos().down();

        // The environment tier refreshes every five ticks, but a clutch window is
        // two or three ticks wide and its groundBlockPos is the block under the
        // feet from that older scan. Probe fresh, or the bucket is aimed at air.
        if ((waterSlot >= 0 || emptySlot >= 0) && (intentClutch || clutchLatch.placed())) {
            GroundProbe probe = probeGround(self);
            if (probe != null) {
                groundDistance = probe.distance();
                ground = probe.block();
            } else {
                // Nothing in reach: the stale environment must not fake a window.
                groundDistance = CLUTCH_PROBE_DEPTH;
                ground = self.getBlockPos().down();
            }
        }

        boolean burning = self.isOnFire() || self.isInLava()
                || (environment != null && environment.isHazardousGround());
        boolean inWater = self.isTouchingWater() || (environment != null && environment.inWater());

        ClutchPlan plan = ClutchSolver.solve(new ClutchFacts(
                intentClutch,
                self.isOnGround(),
                falling,
                self.fallDistance,
                groundDistance,
                inWater,
                burning,
                waterSlot >= 0, waterSlot,
                emptySlot >= 0, emptySlot), clutchLatch);
        lastClutchPlan = plan;

        if (!plan.placesWater() && !plan.picksUpWater()) {
            return;
        }
        // One tick does the whole thing: slot, look, use. The queue drains in order
        // and the rotation is written first, so the use reads the bucket we just
        // selected and the snapped look vector. Waiting a tick for the selection to
        // land would push the placement past the ground.
        if (self.getInventory().selectedSlot != plan.slot()) {
            actuator.holdInHand(plan.slot(), self.getInventory().selectedSlot);
        }
        if (self.isUsingItem()) {
            actuator.clearActiveItem();
            return;
        }

        aimAtGroundTop(self, actuator, ground);
        actuator.useItem(Hand.MAIN_HAND);
        if (plan.placesWater()) {
            waterPlacements++;
        } else {
            waterPickups++;
        }
    }

    /** First solid block below the feet inside bucket reach, or {@code null}. */
    private static GroundProbe probeGround(ServerPlayerEntity self) {
        BlockPos feet = self.getBlockPos();
        for (int dy = 1; dy <= CLUTCH_PROBE_DEPTH; dy++) {
            BlockPos pos = feet.down(dy);
            if (self.getEntityWorld().getBlockState(pos).isSolidBlock(self.getEntityWorld(), pos)) {
                return new GroundProbe(pos, dy - 1.0);
            }
        }
        return null;
    }

    private record GroundProbe(BlockPos block, double distance) {}

    /**
     * Looks at the centre of the ground block's top face. A bucket ray started
     * from the eyes then lands on the top face, so the fluid goes into the
     * block directly above (placement) or is drained from it (pickup).
     */
    private static void aimAtGroundTop(ServerPlayerEntity self, PrimeBotActuator actuator, BlockPos ground) {
        Vec3d topFaceCentre = Vec3d.ofCenter(ground).add(0.0, 0.5, 0.0);
        actuator.snapLookAt(self.getEyePos(), topFaceCentre);
    }

    // ── Totems ──────────────────────────────────────────────────────────

    /**
     * Keeps a death-protection item in the offhand.
     *
     * <p>Vanilla only scans {@code Hand.values()}, so a totem anywhere but a
     * hand saves nobody. The scan covers the whole main inventory: a real
     * player digs a totem out of the backpack, not only off the quick bar. An
     * offhand shield still wins: trading a guard that prevents the hit for a
     * totem that undoes it is a losing exchange.
     */
    private void tickTotem(ServerPlayerEntity self, InventorySnapshot inventory,
                           PrimeBotActuator actuator) {
        if (actuator.getActionQueue().hasPendingOffhandSwap()) {
            lastTotemPlan = TotemPlan.NONE;
            return;
        }

        ItemDescriptor offhand = inventory.offhand();
        boolean offhandEmpty = offhand.itemId() == null || offhand.count() <= 0;
        TotemPlan plan = TotemSolver.solve(new TotemFacts(
                offhandEmpty,
                offhand.capabilities().contains(ItemCapability.DEATH_PROTECTION),
                offhand.capabilities().contains(ItemCapability.DEFENSE_BLOCK),
                firstMainSlotWith(inventory, ItemCapability.DEATH_PROTECTION)));
        lastTotemPlan = plan;

        if (plan.swaps()) {
            actuator.swapOffhandWithSlot(plan.slot());
            totemSwaps++;
        }
    }

    // ── Consumables ─────────────────────────────────────────────────────

    private void tickConsumeBookkeeping(ServerPlayerEntity self) {
        if (consumeCooldownTicks > 0) {
            consumeCooldownTicks--;
        }
        boolean usingConsumable = isUsingConsumable(self);
        if (wasUsingConsumable && !usingConsumable) {
            consumeCooldownTicks = DefenseRhythm.EAT_COOLDOWN_TICKS;
        }
        wasUsingConsumable = usingConsumable;
    }

    private void tickConsume(ServerPlayerEntity self, PrimeBotActuator actuator,
                             double threatDistance, boolean intentConsume) {
        int healSlot = findConsumableSlot(self);
        int splashSlot = findSplashSlot(self);

        ConsumePlan plan = ConsumeSolver.solve(new ConsumeFacts(
                intentConsume,
                self.getHealth(),
                self.getHungerManager().getFoodLevel(),
                healSlot >= 0, healSlot,
                splashSlot >= 0, splashSlot,
                isUsingConsumable(self),
                threatDistance,
                consumeCooldownTicks));
        lastConsumePlan = plan;

        switch (plan.action()) {
            case EAT -> {
                if (plan.slot() >= HOTBAR_SIZE) {
                    // Backpack food: stage it onto the quick bar and start the
                    // bite next tick, when the live selected slot shows it.
                    actuator.holdInHand(plan.slot(), stagingSlot(self));
                } else if (self.getInventory().selectedSlot != plan.slot()) {
                    actuator.selectHotbarSlot(plan.slot());
                } else if (!self.isUsingItem()) {
                    actuator.useItem(Hand.MAIN_HAND);
                    eats++;
                }
            }
            case SPLASH_SELF -> {
                if (plan.slot() >= HOTBAR_SIZE) {
                    // Backpack stock: stage it into a quick-bar cell and throw
                    // next tick, when the live selected slot shows the potion.
                    actuator.holdInHand(plan.slot(), stagingSlot(self));
                } else if (self.getInventory().selectedSlot != plan.slot()) {
                    actuator.selectHotbarSlot(plan.slot());
                } else if (!self.isUsingItem()) {
                    // Straight down: the burst covers the bot's own feet.
                    actuator.snapTo(self.getYaw(), DefenseRhythm.THROW_PITCH_SELF);
                    actuator.useItem(Hand.MAIN_HAND);
                    splashes++;
                    // A throw is not a held use, so the bite bookkeeping never
                    // sees it. Without this the solver would throw the whole
                    // stack, one potion per tick, while the heal is pending.
                    consumeCooldownTicks = DefenseRhythm.EAT_COOLDOWN_TICKS;
                }
            }
            case ABORT -> actuator.clearActiveItem();
            case NONE -> tryBuffSplash(self, actuator, threatDistance);
        }
    }

    /**
     * Tops up strength/swiftness with a splash thrown straight down at the
     * feet when the effect is missing and a threat is near. Healing always
     * wins the tick; this only runs when the heal plan was NONE.
     */
    private void tryBuffSplash(ServerPlayerEntity self, PrimeBotActuator actuator,
                               double threatDistance) {
        // Never buff the opponent: the splash burst covers everything within
        // ~4 blocks, so a buff thrown while the enemy is on top of the bot
        // hands them strength/swiftness too (the user saw potions "thrown at
        // him" when above a bot). Skip while they are inside the burst.
        if (consumeCooldownTicks > 0 || isUsingConsumable(self)
                || threatDistance < SPLASH_SAFE_RADIUS
                || threatDistance > BUFF_THREAT_RANGE) {
            return;
        }
        int slot = findBuffSplashSlot(self);
        if (slot < 0) {
            return;
        }
        if (slot >= HOTBAR_SIZE) {
            actuator.holdInHand(slot, stagingSlot(self));
        } else if (self.getInventory().selectedSlot != slot) {
            actuator.selectHotbarSlot(slot);
        } else {
            actuator.snapTo(self.getYaw(), DefenseRhythm.THROW_PITCH_SELF);
            actuator.useItem(Hand.MAIN_HAND);
            consumeCooldownTicks = DefenseRhythm.EAT_COOLDOWN_TICKS;
        }
    }

    /** Minimum enemy distance for a buff splash: outside the ~4 block burst. */
    private static final double SPLASH_SAFE_RADIUS = 5.0;

    /** Main-inventory slot with a strength/swiftness splash the bot lacks, or -1. */
    private static int findBuffSplashSlot(ServerPlayerEntity self) {
        boolean wantsStrength = self.getStatusEffect(StatusEffects.STRENGTH) == null;
        boolean wantsSwiftness = self.getStatusEffect(StatusEffects.SPEED) == null;
        if (!wantsStrength && !wantsSwiftness) {
            return -1;
        }
        PlayerInventory inventory = self.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isEmpty() || !(stack.getItem() instanceof ThrowablePotionItem)) {
                continue;
            }
            PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
            if (contents == null) {
                continue;
            }
            String path = contents.potion()
                    .flatMap(entry -> entry.getKey().map(key -> key.getValue().getPath()))
                    .orElse("");
            if ((wantsStrength && path.contains("strength"))
                    || (wantsSwiftness && path.contains("swiftness"))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * True when the active item use is a bite (food or a drinkable potion) —
     * not a raised shield, a drawn bow, or a charging crossbow.
     */
    private static boolean isUsingConsumable(ServerPlayerEntity self) {
        if (!self.isUsingItem()) return false;
        ItemStack active = self.getActiveItem();
        return active.contains(DataComponentTypes.FOOD) || isDrinkablePotion(active);
    }

    private static boolean isDrinkablePotion(ItemStack stack) {
        return stack.contains(DataComponentTypes.POTION_CONTENTS)
                && !(stack.getItem() instanceof ThrowablePotionItem);
    }

    // ── Inventory helpers ───────────────────────────────────────────────

    private static int firstSlotWith(InventorySnapshot inventory, ItemCapability capability) {
        if (inventory == null) return -1;
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            if (main.get(slot).capabilities().contains(capability)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * First main inventory slot (0..35) holding the capability.
     *
     * <p>Used for death protection only. A totem gets swapped into the
     * offhand, so its source can be anywhere in the pack.
     */
    private static int firstMainSlotWith(InventorySnapshot inventory, ItemCapability capability) {
        if (inventory == null) return -1;
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            if (main.get(slot).capabilities().contains(capability)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Best hotbar melee weapon with or without shield-breaking ability.
     *
     * <p>Delegates to the shared Phase 17 scorer so the defense and combat
     * passes cannot disagree about the slot. The scorer ranks by damage per
     * second, so a fast sword beats a slow axe when both are candidates.
     */
    private static int bestMeleeSlot(InventorySnapshot inventory, boolean shieldBreak) {
        return EquipmentSolver.bestMeleeSlot(inventory, shieldBreak);
    }

    private static int findItemSlot(ServerPlayerEntity self, Item item) {
        PlayerInventory inventory = self.getInventory();
        for (int slot = 0; slot < INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && stack.isOf(item)) {
                return slot;
            }
        }
        return -1;
    }

    private static int findConsumableSlot(ServerPlayerEntity self) {
        PlayerInventory inventory = self.getInventory();
        for (int slot = 0; slot < INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isEmpty()) continue;
            if (stack.contains(DataComponentTypes.FOOD) || isDrinkablePotion(stack)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Main-inventory slot (0..35) holding a healing-family splash potion, or
     * {@code -1}.
     *
     * <p>Throwing at your own feet only makes sense for potions that heal:
     * a harming pot would hurt the bot, and a strength or swiftness pot is
     * wasted at point-blank. Matching the potion id path keeps this cheap
     * and avoids a status-effect lookup per inventory scan.
     *
     * <p>Scanning the backpack matters once the quick bar is empty: a kit can
     * carry a dozen spare heals that the bot never touches if only slots 0..8
     * are searched. Backpack hits are reported as their inventory index and
     * staged by {@link #stagingSlot}.
     */
    private static int findSplashSlot(ServerPlayerEntity self) {
        PlayerInventory inventory = self.getInventory();
        for (int slot = 0; slot < INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof ThrowablePotionItem
                    && isHealingSplash(stack)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Quick-bar cell that should receive a backpack consumable.
     *
     * <p>An empty cell wins so the item stays quick-barred for the rest of
     * the fight; on a full bar the hand is the fallback, which is where a
     * player would use it from anyway. The equipment pass stages the weapon
     * back out of the backpack on a later tick.
     */
    private static int stagingSlot(ServerPlayerEntity self) {
        PlayerInventory inventory = self.getInventory();
        for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
            if (inventory.getStack(slot).isEmpty()) {
                return slot;
            }
        }
        return inventory.selectedSlot;
    }

    private static boolean isHealingSplash(ItemStack stack) {
        PotionContentsComponent contents = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (contents == null) {
            return false;
        }
        return contents.potion()
                .flatMap(entry -> entry.getKey().map(key -> key.getValue().getPath()))
                .map(path -> path.contains("healing"))
                .orElse(false);
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    private void recordTrace(ActionIntent intent, PlayerObservation targetObs,
                             double threatDistance, float predictedCharge, boolean enemySwung) {
        lastPredictedCharge = predictedCharge;
        trace.addLast(String.format(
                "intent=%s tgt=%s dist=%.2f ch=%.2f eswing=%d shield=%s%s break=%s/%d window=%d"
                        + " clutch=%s eat=%s cd=%d raises=%d lowers=%d axeLowers=%d splash=%d"
                        + " totem=%s/%d swaps=%d",
                intent,
                targetObs == null ? "-" : targetObs.username(),
                threatDistance,
                predictedCharge,
                enemySwung ? 1 : 0,
                lastShieldPlan.action(),
                lastShieldPlan.axeIncoming() ? "(axe)" : "",
                breakSequence.getPhase(),
                breakSequence.getPhaseTicks(),
                breakSequence.guardWindowOpen() ? 1 : 0,
                lastClutchPlan.action(),
                lastConsumePlan.action(),
                consumeCooldownTicks,
                shieldRaises,
                shieldLowers,
                axeLowers,
                splashes,
                lastTotemPlan.action(),
                lastTotemPlan.slot(),
                totemSwaps));
        while (trace.size() > TRACE_LIMIT) {
            trace.removeFirst();
        }
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    public long getShieldRaises() { return shieldRaises; }

    public long getShieldLowers() { return shieldLowers; }

    /** Lowers forced specifically by an incoming axe, never by calm. */
    public long getAxeLowers() { return axeLowers; }

    public long getBreakStarts() { return breakStarts; }

    public long getWaterPlacements() { return waterPlacements; }

    public long getWaterPickups() { return waterPickups; }

    public long getEats() { return eats; }

    public long getSplashes() { return splashes; }

    public float getLastPredictedCharge() { return lastPredictedCharge; }

    public ShieldBreakSequence.Phase getBreakPhase() { return breakSequence.getPhase(); }

    /** Ticks spent in the current shield-break phase. */
    public int getBreakPhaseTicks() { return breakSequence.getPhaseTicks(); }

    public boolean isGuardWindowOpen() { return breakSequence.guardWindowOpen(); }

    /**
     * True while the shield must stay in the mainhand: raising, keeping, or
     * inside the pre-raise sustain window where the next tick's RAISE needs the
     * slot. The equipment pass reads this so it never pulls the weapon back and
     * leaves the guard permanently half-raised.
     */
    public boolean wantsShieldInHand() {
        // An offhand guard occupies no hotbar slot, so it never locks the
        // equipment pass out of the mainhand.
        if (shieldInOffhand) {
            return false;
        }
        return lastShieldPlan.action() == ShieldPlan.Action.RAISE
                || lastShieldPlan.action() == ShieldPlan.Action.KEEP
                || shieldLatch.getThreatStreak() > 0;
    }

    /**
     * True while defense owns the mainhand: a live bite or drink, a queued
     * eat or self-splash, or the shield. A mainhand item-type change cancels
     * the active use next tick and zeroes the attack charge, so the mace and
     * equipment passes must yield instead of selecting over it.
     *
     * <p>The live-use check cannot be replaced by the last plan: the solver
     * returns {@code NONE} for a hurt bite that continues after the CONSUME
     * intent is gone, and only the entity knows the use is still running.
     */
    public boolean wantsMainhand(ServerPlayerEntity self) {
        if (self != null && isUsingConsumable(self)) {
            return true;
        }
        return lastConsumePlan.eats() || lastConsumePlan.splashes()
                || wantsShieldInHand();
    }

    public ShieldPlan getLastShieldPlan() { return lastShieldPlan; }

    public ClutchPlan getLastClutchPlan() { return lastClutchPlan; }

    public ConsumePlan getLastConsumePlan() { return lastConsumePlan; }

    public TotemPlan getLastTotemPlan() { return lastTotemPlan; }

    /** How many times a carried totem was moved into the empty offhand. */
    public long getTotemSwaps() { return totemSwaps; }

    /** Ticks left before the next bite may start, after finishing one. */
    public int getConsumeCooldownTicks() { return consumeCooldownTicks; }

    public EnemyChargeTracker getChargeTracker() { return chargeTracker; }

    /** Drops all per-life state; call on destroy and respawn. */
    public void reset() {
        shieldLatch.reset();
        chargeTracker.reset();
        breakSequence.reset();
        clutchLatch.reset();
        consumeCooldownTicks = 0;
        wasUsingConsumable = false;
        shieldInOffhand = false;
        shieldRaises = 0;
        shieldLowers = 0;
        axeLowers = 0;
        breakStarts = 0;
        waterPlacements = 0;
        waterPickups = 0;
        eats = 0;
        splashes = 0;
        totemSwaps = 0;
        lastPredictedCharge = 0.0f;
        lastShieldPlan = ShieldPlan.NONE;
        lastClutchPlan = ClutchPlan.NONE;
        lastConsumePlan = ConsumePlan.NONE;
        lastTotemPlan = TotemPlan.NONE;
        trace.clear();
    }
}
