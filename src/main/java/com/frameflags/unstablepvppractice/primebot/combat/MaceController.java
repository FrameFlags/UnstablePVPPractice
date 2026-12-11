package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.MovementIntent;
import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Per-bot execution bridge for the mace opener.
 *
 * <p>Resolves the same hostile target the decision engine scored against,
 * copies the live kinematics into {@link MaceFacts}, asks the pure
 * {@link MaceSolver} for a plan, and queues every write through
 * {@link PrimeBotActuator}. The controller never changes entity state directly.
 *
 * <p>Once an opener starts it keeps priority until it returns to
 * {@link MacePhase#IDLE}; the melee pass is suspended for the same window by
 * {@code PrimeBotPlayerEntity}. Without that latch a close-range melee winner
 * would abort the dive halfway down.
 */
public final class MaceController {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("PrimeBot/Mace");

    private static final int MAX_TRACE_LINES = 160;
    /** Damage taken inside this window counts as being under fire. */
    private static final long DAMAGE_WINDOW_TICKS = 60L;
    /** Abort a dive below this health fraction while under fire. */
    private static final float ABORT_HEALTH_FRACTION = 0.6f;
    /** Backoff after an aborted dive so the solver cannot re-commit at once. */
    private static final int ABORT_COOLDOWN_TICKS = 80;

    private final MaceDifficulty difficulty;
    private final SplittableRandom random;
    private final ArrayDeque<String> trace = new ArrayDeque<>();

    private MacePhase phase = MacePhase.IDLE;
    private int phaseTicks;
    private int cooldownTicks;
    private int lastHurtTime;
    private long lastDamageTick = -1L;
    private long maceAborts;
    private int travelGroundTicks;
    private int elytraHomeSlot = -1;
    private boolean attackQueuedThisPhase;
    private boolean rechainDecided;
    private boolean rechainAllowed;
    private boolean chunkGuarded;

    // ── Diagnostics ─────────────────────────────────────────────────────

    private long attempts;
    private long smashes;
    private long fallResets;
    private long recoveries;
    private long rechains;
    private long chunkGuards;
    private long missedRockets;
    private long groundLaunches;
    private long elytraLaunches;
    private long aimJitterTicks;
    private String lastTargetName = "";
    private MacePlan lastPlan = MacePlan.IDLE;

    // Per-smash-episode gate counts. Classified in the same order as the
    // solver's attack gates and logged when the phase leaves SMASHING, so a
    // failed dive says WHY it failed instead of only how long it lasted.
    private int smashGateTicks;
    private int smashGateGround;
    private int smashGateGliding;
    private int smashGateFall;
    private int smashGateReach;
    private int smashGateSlow;
    private int smashGateCooldown;
    private int smashGateWindow;
    private int smashGateOther;
    private int smashGateIssued;

    // Per-episode phase histogram, logged when an opener ends. A dive that
    // never reaches SMASHING then says which phase ate the time instead of
    // only that no smash happened.
    private final int[] episodePhaseTicks = new int[MacePhase.values().length];
    /** Ticks in the current episode and how many of them were a committed dive. */
    private int episodeTotalTicks;
    private int episodeCommitTicks;
    /** Cruise ticks without closing distance; recorded cruises stalled for good. */
    private int travelStallTicks;
    private double lastTravelDistance = -1.0;
    /** Hard rest after a failed opener so melee gets the bot back. */
    private int restTicks;

    /**
     * A cruise that has not closed distance for this long is not traveling,
     * it is loitering. Recorded episodes spent 610-698 ticks in TRAVELING
     * with no dive at all while melee was suspended.
     */
    private static final int TRAVEL_STALL_LIMIT = 80;
    /** Whole-episode budget without ever entering a committed dive phase. */
    private static final int EPISODE_BUDGET_TICKS = 240;
    /** Rest after a failed opener before the mace may claim the bot again. */
    private static final int FAILED_EPISODE_REST = 100;

    /** Perfect execution; existing tests and the {@code default} profile use this. */
    public MaceController() {
        this(HumanizationSettings.PERFECT, 0L);
    }

    /**
     * @param settings execution noise for this bot
     * @param seed     deterministic random seed, normally the bot's UUID bits
     */
    public MaceController(HumanizationSettings settings, long seed) {
        this.difficulty = MaceDifficulty.fromHumanization(settings);
        this.random = new SplittableRandom(seed);
    }

    /**
     * Executes the mace pass for one bot.
     *
     * @param self      live player entity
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
        tick(self, state, inventory, selfTeam, decision, actuator, false, false);
    }

    /**
     * Executes the mace pass, optionally yielding to a pearl that is in flight.
     *
     * @param blocked true when the pearl controller owns the current opener
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean blocked) {
        tick(self, state, inventory, selfTeam, decision, actuator, blocked, false);
    }

    /**
     * Executes the mace pass, yielding the hand to defense while it eats,
     * drinks or guards.
     *
     * <p>A mainhand item-type change aborts the active use next tick, so a
     * mace reselect during a bite starves the heal and the attack charge.
     * The phase freezes instead of releasing: the opener resumes where it
     * stopped, and its movement latch stays with it for the duration.
     *
     * @param blocked  true when the pearl controller owns the current opener
     * @param handOwned true while the defense pass owns the mainhand
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean blocked,
                     boolean handOwned) {
        if (self == null || self.isRemoved() || state == null
                || inventory == null || decision == null || actuator == null) {
            release(actuator);
            return;
        }

        if (cooldownTicks > 0) cooldownTicks--;
        // A failed opener rests: the latch would otherwise keep suspending
        // melee while the mace retries a phase it cannot finish.
        if (restTicks > 0) {
            restTicks--;
            if (phase == MacePhase.IDLE) {
                return;
            }
        }
        if (handOwned) {
            return;
        }
        if (blocked && phase == MacePhase.IDLE) {
            return;
        }

        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        boolean active = phase != MacePhase.IDLE;
        boolean travelIntent = winner == GoalType.PURSUIT;
        if (!active && winner != GoalType.MACE_DIVE && !travelIntent) {
            return;
        }
        if (winner == GoalType.EMERGENCY_SURVIVAL) {
            // Defense owns the clutch; a dive would fight its inputs.
            release(actuator);
            return;
        }

        long now = self.getEntityWorld().getTime();
        if (self.hurtTime > lastHurtTime) {
            lastDamageTick = now;
        }
        lastHurtTime = self.hurtTime;
        // Taking hits mid-dive is the one moment the opener must yield: abort
        // the dive (keeping flight - the elytra is never stripped in the air)
        // and back off so the solver cannot re-commit next tick. The
        // chestplate returns through the equipment pass once grounded.
        // Also counts a wounded bot that is still gliding: flight is kept
        // (never stripped in the air), but the opener stops committing.
        if ((phase == MacePhase.DIVING || self.isFallFlying())
                && lastDamageTick >= 0
                && now - lastDamageTick <= DAMAGE_WINDOW_TICKS
                && self.getHealth() <= self.getMaxHealth() * ABORT_HEALTH_FRACTION) {
            release(actuator);
            cooldownTicks = ABORT_COOLDOWN_TICKS;
            maceAborts++;
            return;
        }

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null
                ? null
                : self.getEntityWorld().getEntityById(targetObs.entityId());
        boolean targetValid = target != null && !target.isRemoved() && target.isAlive();
        boolean visible = targetObs != null && targetObs.isVisible();

        Vec3d targetPos = targetValid ? target.getPos() : self.getPos();
        double targetHeight = targetValid ? target.getHeight() : 0.0;
        int targetRegenTicks = target instanceof LivingEntity living ? living.timeUntilRegen : 0;
        Vec3d targetVelocity = targetValid ? target.getVelocity() : Vec3d.ZERO;
        boolean chunkLoaded = targetValid
                && self.getEntityWorld().isChunkLoaded(target.getBlockPos());

        if (targetValid && !chunkLoaded && phase.isAirborne()) {
            if (!chunkGuarded) {
                chunkGuarded = true;
                chunkGuards++;
            }
        }

        int maceSlot = findSmashSlot(self, inventory);
        if (!active && travelIntent && maceSlot < 0) {
            // PURSUIT is a shared goal; only a mace kit may enter the cruise.
            return;
        }
        int fireworkSlot = findHotbar(inventory, ItemCapability.AERIAL_BOOST);
        int windSlot = findHotbar(inventory, ItemCapability.MOBILITY_PROPEL);
        int pearlSlot = findHotbar(inventory, ItemCapability.MOBILITY_TELEPORT);
        int scannedElytraSlot = findHotbar(inventory, ItemCapability.GLIDE);
        if (scannedElytraSlot >= 0) {
            elytraHomeSlot = scannedElytraSlot;
        }
        int elytraSlot = scannedElytraSlot >= 0 ? scannedElytraSlot : elytraHomeSlot;
        boolean elytraEquipped = self.getEquippedStack(EquipmentSlot.CHEST)
                .getItem() == net.minecraft.item.Items.ELYTRA;
        boolean hasElytra = elytraEquipped
                || inventory.capabilities().contains(ItemCapability.GLIDE);

        // The takeoff timeout must measure the current ground streak, not the
        // whole phase: a cruise that briefly lands would otherwise park itself.
        travelGroundTicks = phase == MacePhase.TRAVELING && self.isOnGround()
                ? travelGroundTicks + 1
                : 0;

        MaceFacts facts = new MaceFacts(
                self.getEntityWorld().getTime(),
                targetValid,
                visible,
                chunkLoaded,
                targetPos.x, targetPos.y, targetPos.z, targetHeight,
                targetRegenTicks,
                targetVelocity.x, targetVelocity.y, targetVelocity.z,
                self.getX(), self.getY(), self.getZ(), self.getEyeY(),
                self.getYaw(), self.getVelocity().y,
                self.isOnGround(), self.isFallFlying(), self.fallDistance,
                self.getAttackCooldownProgress(0.0f),
                self.hasStatusEffect(StatusEffects.SLOW_FALLING),
                travelGroundTicks,
                maceSlot >= 0, maceSlot,
                hasElytra, elytraSlot, elytraEquipped,
                fireworkSlot >= 0, fireworkSlot,
                windSlot >= 0, windSlot,
                pearlSlot >= 0, pearlSlot,
                cooldownTicks,
                travelIntent);

        if (phase == MacePhase.RECHAINING && cooldownTicks <= 0 && !rechainDecided) {
            rechainAllowed = random.nextDouble() < difficulty.rechainChance();
            rechainDecided = true;
        }

        if (phase != MacePhase.IDLE) {
            episodePhaseTicks[phase.ordinal()]++;
            episodeTotalTicks++;
            if (phase == MacePhase.CLIMBING || phase == MacePhase.DIVING
                    || phase == MacePhase.UNEQUIPPING || phase == MacePhase.SMASHING
                    || phase == MacePhase.BOUNCING) {
                episodeCommitTicks++;
            }
        }
        // Not-progressing watchdog: a cruise that stops closing distance, or an
        // episode that never commits to a dive, must not suspend melee forever.
        if (phase == MacePhase.TRAVELING && facts.targetValid()) {
            double distance = facts.targetDistance();
            if (lastTravelDistance >= 0.0 && distance < lastTravelDistance - 0.25) {
                travelStallTicks = 0;
            } else {
                travelStallTicks++;
            }
            lastTravelDistance = distance;
        } else {
            lastTravelDistance = -1.0;
            travelStallTicks = 0;
        }
        if (travelStallTicks > TRAVEL_STALL_LIMIT
                || (episodeTotalTicks > EPISODE_BUDGET_TICKS && episodeCommitTicks == 0)) {
            restTicks = FAILED_EPISODE_REST;
            release(actuator);
            return;
        }
        // A queued smash that did not land keeps the fall distance (a landed
        // mace hit resets it). If the mace is recharged and the target is
        // still inside reach, the latch must not waste the rest of the dive:
        // one miss per phase was a silent smash killer.
        if (phase == MacePhase.SMASHING
                && attackQueuedThisPhase
                && facts.fallDistance() >= MaceSolver.MIN_FALL
                && facts.attackCooldown() >= MaceSolver.SMASH_MIN_CHARGE
                && facts.targetReach() <= MaceSolver.SMASH_ATTACK_RANGE) {
            attackQueuedThisPhase = false;
        }

        MacePlan plan;
        try {
            plan = MaceSolver.solve(facts, phase, phaseTicks, difficulty, rechainAllowed);
        } catch (RuntimeException e) {
            release(actuator);
            throw e;
        }
        lastPlan = plan;
        lastTargetName = targetObs == null ? "" : targetObs.username();

        applyAim(self, actuator, plan);
        applyMovement(actuator, plan, active);
        applyActions(self, target, targetValid, maceSlot, fireworkSlot, windSlot,
                 pearlSlot,
                elytraSlot, actuator, plan);
        if (phase == MacePhase.SMASHING) {
            countSmashGates(facts, plan);
        }
        recordTrace(facts, plan);

        transition(plan);
    }

    // ── Actuation ───────────────────────────────────────────────────────

    private void applyAim(ServerPlayerEntity self, PrimeBotActuator actuator, MacePlan plan) {
        if (!plan.aim()) return;
        RotationMath.Rotation rotation = RotationMath.lookAt(
                self.getEyePos(), new Vec3d(plan.aimX(), plan.aimY(), plan.aimZ()));
        double error = difficulty.aimErrorDegrees();
        boolean jitter = error > 0.0
                && phase != MacePhase.LAUNCHING
                && phase != MacePhase.EQUIPPING;
        if (jitter) {
            rotation = new RotationMath.Rotation(
                    rotation.yaw() + (float) random.nextDouble(-error, error),
                    rotation.pitch() + (float) random.nextDouble(-error, error));
            aimJitterTicks++;
        }
        actuator.snapTo(rotation.yaw(), rotation.pitch());
    }

    private static void applyMovement(PrimeBotActuator actuator, MacePlan plan, boolean wasActive) {
        if (plan.forward()) {
            actuator.setMovementIntent(new MovementIntent(1.0f, 0.0f, false, false, false));
        } else if (wasActive || plan.engaged()) {
            actuator.stopMoving();
        }
    }

    private void applyActions(ServerPlayerEntity self,
                              Entity target,
                              boolean targetValid,
                              int maceSlot,
                              int fireworkSlot,
                              int windSlot,
                               int pearlSlot,
                              int elytraSlot,
                              PrimeBotActuator actuator,
                              MacePlan plan) {
        int staging = self.getInventory().selectedSlot;
        boolean maceStagedThisTick = false;
        if (plan.equipElytra() && elytraSlot >= 0) {
            swapChest(actuator, elytraSlot);
        } else if (plan.unequipElytra() && elytraSlot >= 0) {
            swapChest(actuator, elytraSlot);
        }
        if (plan.stopGliding()) {
            actuator.stopGliding();
        } else if (plan.startGliding()) {
            actuator.startGliding();
        }

        if (plan.usePearl() && pearlSlot >= 0) {
            Vec3d eye = self.getEyePos();
            Vec3d velocity = targetValid && target != null ? target.getVelocity() : Vec3d.ZERO;
            PearlTrajectory.Aim aim = PearlTrajectory.aimAt(
                    new PearlTrajectory.Vec3(eye.x, eye.y, eye.z),
                    new PearlTrajectory.Vec3(plan.aimX(), plan.aimY(), plan.aimZ()),
                    1.8,
                    new PearlTrajectory.Vec3(velocity.x, velocity.y, velocity.z));
            actuator.snapTo(aim.yaw(), aim.pitch());
            actuator.holdInHand(pearlSlot, staging);
            actuator.useItem(Hand.MAIN_HAND);
        }
        if (plan.useWindCharge() && windSlot >= 0) {
            actuator.holdInHand(windSlot, staging);
            actuator.useItem(Hand.MAIN_HAND);
        }
        if (plan.useFirework() && fireworkSlot >= 0) {
            if (difficulty.missRocketChance() > 0.0
                    && random.nextDouble() < difficulty.missRocketChance()) {
                missedRockets++;
            } else {
                actuator.holdInHand(fireworkSlot, staging);
                actuator.useItem(Hand.MAIN_HAND);
            }
        }
        if (plan.selectMace() && maceSlot >= 0
                && (maceSlot >= 9 || self.getInventory().selectedSlot != maceSlot)) {
            actuator.holdInHand(maceSlot, staging);
            maceStagedThisTick = true;
        }
        if (plan.jump()) {
            actuator.requestJump();
        }
        // Melee may have left the Breach mace in hand. Stage the smash mace on
        // the swing tick itself, or the smash lands with the wrong enchantment.
        if (plan.attack() && maceSlot >= 0 && maceSlot < 9 && !maceStagedThisTick
                && self.getInventory().selectedSlot != maceSlot) {
            actuator.holdInHand(maceSlot, staging);
            maceStagedThisTick = true;
        }
        if (plan.attack() && targetValid && target != null && maceSlot >= 0
                && !attackQueuedThisPhase
                && (maceStagedThisTick
                        ? actuator.attackAfterOwnSelection(target)
                        : actuator.attack(target))) {
            attempts++;
            attackQueuedThisPhase = true;
        }
    }

    // ── Phase state ─────────────────────────────────────────────────────

    /**
     * Swaps the chest slot with the elytra's slot. A hotbar elytra goes through
     * the dedicated chest/hotbar action; a backpack elytra goes through the
     * armor swap, which is symmetric and puts the worn chestplate back where
     * the elytra came from, so equip and unequip are the same call.
     */
    private static void swapChest(PrimeBotActuator actuator, int elytraSlot) {
        if (elytraSlot <= 8) {
            actuator.swapChestWithHotbar(elytraSlot);
            return;
        }
        actuator.equipArmor(elytraSlot, EquipmentSlot.CHEST);
    }

    private void transition(MacePlan plan) {
        if (plan.cooldownTicks() >= 0) {
            cooldownTicks = plan.cooldownTicks();
        }
        MacePhase next = plan.nextPhase();
        if (next == phase) {
            phaseTicks++;
            return;
        }

        MacePhase previous = phase;
        if (previous == MacePhase.SMASHING && next != MacePhase.SMASHING) {
            logSmashSummary();
        }
        if (next == MacePhase.IDLE && previous != MacePhase.IDLE && episodeCommitTicks == 0) {
            // The opener ended without ever committing: rest before retrying.
            restTicks = FAILED_EPISODE_REST;
        }
        if ((next == MacePhase.IDLE && previous != MacePhase.IDLE)
                || (next == MacePhase.RECHAINING
                        && previous != MacePhase.RECHAINING
                        && previous != MacePhase.IDLE)) {
            logEpisode();
        }
        if (next == MacePhase.RECOVERY) {
            recoveries++;
        }
        if (previous == MacePhase.RECHAINING) {
            rechainDecided = false;
            rechainAllowed = false;
            if (next == MacePhase.EQUIPPING || next == MacePhase.LAUNCHING) {
                rechains++;
            }
        }
        if (previous == MacePhase.IDLE) {
            if (next == MacePhase.EQUIPPING) elytraLaunches++;
            if (next == MacePhase.LAUNCHING) groundLaunches++;
        }
        if (next == MacePhase.IDLE) {
            chunkGuarded = false;
        }

        phase = next;
        phaseTicks = 0;
        attackQueuedThisPhase = false;
    }

    /**
     * Vanilla mace {@code postDamageEntity} calls {@code onLanding()} only when
     * the smash deals bonus damage, which zeroes {@code fallDistance}. The
     * player entity calls this when it observes that reset, making it the
     * authoritative landed-smash signal.
     */
    public void onFallReset() {
        fallResets++;
        if (phase == MacePhase.SMASHING || phase == MacePhase.BOUNCING
                || phase == MacePhase.RECOVERY) {
            smashes++;
        }
    }

    private void recordTrace(MaceFacts facts, MacePlan plan) {
        // One letter per queued action: which solver row fired, not just what
        // the facts looked like.
        StringBuilder actions = new StringBuilder();
        if (plan.useWindCharge()) actions.append('W');
        if (plan.usePearl()) actions.append('P');
        if (plan.useFirework()) actions.append('F');
        if (plan.attack()) actions.append('A');
        if (plan.jump()) actions.append('J');
        if (plan.equipElytra()) actions.append('E');
        if (plan.unequipElytra()) actions.append('U');
        if (actions.isEmpty()) actions.append('-');
        trace.addLast(String.format(
                "ph=%s t=%d cd=%d dist=%.2f h=%.2f gnd=%d glide=%d fall=%.2f chg=%.2f sf=%d"
                        + " ely=%d eq=%d fw=%d wc=%d prl=%d mace=%d trv=%d rgn=%d rch=%.2f"
                        + " aim=%d fwd=%d atk=%d act=%s next=%s",
                phase, phaseTicks, cooldownTicks, facts.targetDistance(),
                facts.heightAboveTarget(), facts.onGround() ? 1 : 0,
                facts.gliding() ? 1 : 0, facts.fallDistance(),
                facts.attackCooldown(), facts.slowFalling() ? 1 : 0,
                facts.hasElytra() ? 1 : 0, facts.elytraEquipped() ? 1 : 0,
                facts.hasFirework() ? 1 : 0, facts.hasWindCharge() ? 1 : 0,
                facts.hasPearl() ? 1 : 0,
                facts.hasMace() ? 1 : 0, facts.travelIntent() ? 1 : 0,
                facts.targetRegenTicks(), facts.targetReach(),
                plan.aim() ? 1 : 0, plan.forward() ? 1 : 0,
                plan.attack() ? 1 : 0, actions, plan.nextPhase()));
        while (trace.size() > MAX_TRACE_LINES) {
            trace.removeFirst();
        }
    }

    /**
     * Classifies one SMASHING tick against the solver's attack gates, in the
     * same order the solver checks them, so the summary attributes every tick
     * to the first gate that failed.
     */
    private void countSmashGates(MaceFacts facts, MacePlan plan) {
        smashGateTicks++;
        if (facts.onGround()) {
            smashGateGround++;
        } else if (facts.gliding()) {
            smashGateGliding++;
        } else if (facts.fallDistance() < MaceSolver.MIN_FALL) {
            smashGateFall++;
        } else if (facts.targetReach() > MaceSolver.SMASH_ATTACK_RANGE) {
            smashGateReach++;
        } else if (facts.slowFalling()) {
            smashGateSlow++;
        } else if (facts.attackCooldown() < MaceSolver.SMASH_MIN_CHARGE) {
            smashGateCooldown++;
        } else if (!DamageWindowSolver.windowOpen(facts.targetRegenTicks())) {
            smashGateWindow++;
        } else if (plan.attack()) {
            smashGateIssued++;
        } else {
            smashGateOther++;
        }
    }

    /** Logs the gate histogram of the dive that just ended and resets it. */
    private void logSmashSummary() {
        if (smashGateTicks > 0) {
            LOGGER.info("[PrimeBot] smash dive: ticks={} gnd={} glide={} fall={}"
                            + " reach={} slow={} charge={} window={} other={} issued={}",
                    smashGateTicks, smashGateGround, smashGateGliding,
                    smashGateFall, smashGateReach, smashGateSlow,
                    smashGateCooldown, smashGateWindow, smashGateOther,
                    smashGateIssued);
        }
        smashGateTicks = 0;
        smashGateGround = 0;
        smashGateGliding = 0;
        smashGateFall = 0;
        smashGateReach = 0;
        smashGateSlow = 0;
        smashGateCooldown = 0;
        smashGateWindow = 0;
        smashGateOther = 0;
        smashGateIssued = 0;
    }

    /**
     * Logs the phase histogram of the episode that just ended and resets it.
     * Reads as {@code mace episode: equipping=12 launching=3 ... (total=40)}.
     */
    private void logEpisode() {
        int total = 0;
        StringBuilder counts = new StringBuilder();
        for (MacePhase p : MacePhase.values()) {
            int n = episodePhaseTicks[p.ordinal()];
            if (n <= 0) {
                continue;
            }
            if (counts.length() > 0) {
                counts.append(' ');
            }
            counts.append(p.name().toLowerCase(java.util.Locale.ROOT)).append('=').append(n);
            total += n;
        }
        if (total > 0) {
            LOGGER.info("[PrimeBot] mace episode: {} (total={} commit={})",
                    counts, total, episodeCommitTicks);
            java.util.Arrays.fill(episodePhaseTicks, 0);
            episodeTotalTicks = 0;
            episodeCommitTicks = 0;
            travelStallTicks = 0;
            lastTravelDistance = -1.0;
        }
    }

    private void release(PrimeBotActuator actuator) {
        if (phase != MacePhase.IDLE && actuator != null) {
            actuator.stopMoving();
        }
        logEpisode();
        phase = MacePhase.IDLE;
        phaseTicks = 0;
        cooldownTicks = 0;
        attackQueuedThisPhase = false;
        rechainDecided = false;
        rechainAllowed = false;
        chunkGuarded = false;
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public MacePhase getPhase() {
        return phase;
    }

    public int getPhaseTicks() {
        return phaseTicks;
    }

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    public boolean isEngaged() {
        return phase != MacePhase.IDLE;
    }

    public MaceDifficulty getDifficulty() {
        return difficulty;
    }

    public long getAttempts() {
        return attempts;
    }

    /** Landed mace smashes, counted from the vanilla fall reset. */
    public long getSmashes() {
        return smashes;
    }

    public long getFallResets() {
        return fallResets;
    }

    public long getRecoveries() {
        return recoveries;
    }

    public long getRechains() {
        return rechains;
    }

    public long getChunkGuards() {
        return chunkGuards;
    }

    public long getMissedRockets() {
        return missedRockets;
    }

    public long getGroundLaunches() {
        return groundLaunches;
    }

    public long getElytraLaunches() {
        return elytraLaunches;
    }

    public long getAimJitterTicks() {
        return aimJitterTicks;
    }

    public String getLastTargetName() {
        return lastTargetName;
    }

    public MacePlan getLastPlan() {
        return lastPlan;
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    /** Drops per-life state and counters; call on destroy and respawn. */
    public void reset() {
        phase = MacePhase.IDLE;
        phaseTicks = 0;
        cooldownTicks = 0;
        restTicks = 0;
        episodeTotalTicks = 0;
        episodeCommitTicks = 0;
        travelStallTicks = 0;
        lastTravelDistance = -1.0;
        java.util.Arrays.fill(episodePhaseTicks, 0);
        elytraHomeSlot = -1;
        attackQueuedThisPhase = false;
        rechainDecided = false;
        rechainAllowed = false;
        chunkGuarded = false;
        attempts = 0;
        smashes = 0;
        fallResets = 0;
        recoveries = 0;
        rechains = 0;
        chunkGuards = 0;
        missedRockets = 0;
        groundLaunches = 0;
        elytraLaunches = 0;
        aimJitterTicks = 0;
        lastTargetName = "";
        lastPlan = MacePlan.IDLE;
        trace.clear();
    }

    /**
     * The smash mace, not just any mace. Wind Burst only fires at
     * {@code fallDistance >= 1.5} and never while elytra-flying, and Density is
     * what scales smash damage; Breach is the ground-swing enchantment and is
     * exclusive with Density. Kits ship both maces, so taking the first one
     * would smash with Breach after a melee swap and lose both the bonus
     * damage and the relaunch.
     */
    private static int findSmashSlot(ServerPlayerEntity self, InventorySnapshot inventory) {
        int burst = findEnchantedHotbar(self, Enchantments.WIND_BURST);
        if (burst >= 0) return burst;
        int density = findEnchantedHotbar(self, Enchantments.DENSITY);
        if (density >= 0) return density;
        return findHotbar(inventory, ItemCapability.SMASH_ATTACK);
    }

    /** First hotbar stack carrying the enchantment, never its name. */
    private static int findEnchantedHotbar(ServerPlayerEntity self,
                                           RegistryKey<Enchantment> enchantment) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = self.getInventory().getStack(slot);
            if (stack.isEmpty()) continue;
            ItemEnchantmentsComponent enchantments = stack.get(DataComponentTypes.ENCHANTMENTS);
            if (enchantments == null) continue;
            int level = enchantments.getEnchantments().stream()
                    .filter(entry -> entry.getKey().map(enchantment::equals).orElse(false))
                    .mapToInt(enchantments::getLevel)
                    .max()
                    .orElse(0);
            if (level > 0) return slot;
        }
        return -1;
    }

    private static int findHotbar(InventorySnapshot inventory, ItemCapability capability) {
        // Hotbar is the sublist at the front, so a quick-barred item wins; a
        // backpack item is reported as a main-inventory index and staged into
        // the hand by the caller.
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (descriptor.count() > 0 && descriptor.capabilities().contains(capability)) {
                return slot;
            }
        }
        return -1;
    }
}
