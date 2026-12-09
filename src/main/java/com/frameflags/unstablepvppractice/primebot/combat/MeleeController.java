package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.MovementIntent;
import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationConstraints;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;
import com.frameflags.unstablepvppractice.primebot.policy.BcAttackGate;
import com.frameflags.unstablepvppractice.primebot.tuning.HumanizationSettings;

import net.minecraft.enchantment.Enchantments;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Per-bot melee execution controller: the bridge between the decision engine's
 * {@code MELEE_ENGAGE} goal and the actuation layer.
 *
 * <p>Each tick it resolves the same hostile target the decision engine scored
 * against ({@link GoalContextFactory#selectHostileTarget}), reads the live
 * attack charge, ground state, descent state and look alignment, runs the pure
 * {@link MeleeRhythmSolver}, and applies the result: spacing movement, sprint
 * release (W-tap), one-shot jump-reset, and a charged attack action.
 *
 * <p>Engagement rule: the controller acts while the decision winner is
 * {@link GoalType#MELEE_ENGAGE}, {@link GoalType#SHIELD_BREAK},
 * {@link GoalType#EXPLOSIVE_ASSAULT} or {@link GoalType#EMERGENCY_SURVIVAL}.
 * Under {@link GoalType#EMERGENCY_SURVIVAL} it only arms and releases the
 * charged attack — no spacing, no sprint, no jump — because the escape layers
 * own movement in a panic and a wounded bot must still answer a full swing.
 * On disengage it drops movement once so stale inputs never leak into a
 * different goal.
 *
 * <p>All writes go through the Phase 2 actuator, which applies inputs before
 * vanilla physics runs — the controller itself never touches entity state.
 */
public final class MeleeController {

    /** Distance inside which the aim uses the fast close-quarter turn. */
    private static final double CLOSE_AIM_RANGE = 3.5;
    /** Fast but still finite: a human flick, not an instant snap. */
    private static final RotationConstraints CLOSE_TURN =
            new RotationConstraints(35.0f, 35.0f);

    private final WTapLatch latch = new WTapLatch();
    private final MeleeHumanizer humanizer;
    private final BcAttackGate bcGate;

    private int jumpCooldownTicks;
    private int footworkTicks;
    private long breachSwaps;
    private boolean engaged;
    private boolean wasEngaged;

    // Aim is stepped toward the target at a human hand speed instead of
    // snapping. A target that circles behind costs the turn, which is exactly
    // the cost a player pays; an instant 180 looks like a cheat from the
    // receiving side even though the engine allows it.
    private float aimYaw;
    private float aimPitch;

    // ── Diagnostics ─────────────────────────────────────────────────────

    private long swings;
    private long critSwings;
    private long sprintSwings;
    private long guardSwings;
    private long jumps;
    private long whiffs;
    private long aimMisses;
    private long forcedMisses;
    private long reactionSuppressedTicks;
    private long friendlySuppressedTicks;
    private long bcVetoes;
    private long strafeTicks;
    private long circlingTicks;
    private long wallGuardTicks;
    private long comboBreakTicks;
    private long comboBreakJumps;
    private float minSwingCharge = 1.0f;
    private float lastSwingCharge = -1.0f;
    private String lastTargetName = "";
    private MeleePlan lastPlan = MeleePlan.IDLE;
    private MeleeFootworkPlan lastFootwork = MeleeFootworkPlan.IDLE;

    /** Perfect Phase 6/7 execution; existing tests and the {@code default} profile use this. */
    public MeleeController() {
        this(HumanizationSettings.PERFECT, 0L);
    }

    public MeleeController(HumanizationSettings settings, long seed) {
        this(settings, seed, false);
    }

    /**
     * @param settings execution noise for this bot
     * @param seed     deterministic random seed, normally the bot's UUID bits
     * @param bcAttack veto rule swings with the cloned attack head
     */
    public MeleeController(HumanizationSettings settings, long seed, boolean bcAttack) {
        this.humanizer = new MeleeHumanizer(settings, seed);
        this.bcGate = new BcAttackGate(bcAttack);
    }

    private final java.util.ArrayDeque<String> trace = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Long> swingTicks = new java.util.ArrayDeque<>();

    /** World ticks at which a swing was queued (bounded diagnostic). */
    public java.util.List<Long> getSwingTicks() {
        return java.util.List.copyOf(swingTicks);
    }

    /**
     * A fully charged sword swing's nominal damage.
     *
     * <p>Only ever compared against a crystal blast's prediction, which is 16
     * to 40 on this engine, so the exact enchantment does not change the
     * decision: the number exists to keep the ranking in one place instead of
     * a boolean priority ladder that the spear and the mace would each extend.
     */
    static final double MELEE_WINDOW_DAMAGE = 7.0;

    /** Windows the sword gave up to a queued crystal; diagnostics only. */
    public int getWindowYields() {
        return windowYields;
    }

    private int windowYields;

    private void recordTrace(ServerPlayerEntity self, Entity target, MeleeFacts facts, MeleePlan plan,
                             MeleeFootworkPlan footwork,
                             boolean shieldRaised, boolean guardWindow, boolean whiff) {
        int targetRegen = target instanceof net.minecraft.entity.LivingEntity living ? living.timeUntilRegen : -1;
        int targetHurt = target instanceof net.minecraft.entity.LivingEntity living ? living.hurtTime : -1;
        // Engine-level answer to "can this target take a player hit right now". It catches
        // gates outside our own model, e.g. a player still inside the login grace period.
        int engineHittable = 0;
        if (target instanceof ServerPlayerEntity other) {
            engineHittable = other.isInvulnerableTo(
                    self.getDamageSources().playerAttack(self)) ? 0 : 1;
        }
        int targetBlocking = target instanceof net.minecraft.entity.LivingEntity living && living.isBlocking() ? 1 : 0;
        trace.addLast(String.format(
                "dist=%.2f dot=%.2f ch=%.2f gnd=%d fall=%d vuln=%d spr=%d jmp=%d atk=%d crit=%d jc=%d"
                        + " aspr=%d vy=%.3f fd=%.3f tg=%d th=%d hit=%d guard=%d bsw=%d tblk=%d wh=%d rt=%d"
                        + " st=%.2f fwd=%.2f cb=%d wg=%d ci=%d hurt=%d",
                facts.distance(), facts.facingDot(), facts.charge(),
                facts.onGround() ? 1 : 0, facts.falling() ? 1 : 0,
                facts.targetVulnerable() ? 1 : 0,
                plan.sprint() ? 1 : 0, plan.jump() ? 1 : 0,
                plan.attack() ? 1 : 0, plan.critExpected() ? 1 : 0,
                facts.jumpCooldownTicks(),
                self.isSprinting() ? 1 : 0,
                self.getVelocity().y,
                self.fallDistance,
                targetRegen,
                targetHurt,
                engineHittable,
                shieldRaised ? 1 : 0,
                guardWindow ? 1 : 0,
                targetBlocking,
                whiff ? 1 : 0,
                humanizer.reactionTicksRemaining(),
                footwork.strafe(),
                footwork.forward(),
                footwork.comboBreak() ? 1 : 0,
                footwork.wallGuard() ? 1 : 0,
                footwork.circling() ? 1 : 0,
                self.hurtTime));
        while (trace.size() > 160) {
            trace.removeFirst();
        }
    }

    private void recordSwingTick(ServerPlayerEntity self) {
        while (swingTicks.size() >= 64) {
            swingTicks.removeFirst();
        }
        swingTicks.addLast(self.getEntityWorld().getTime());
    }

    /** Diagnostic trace of the most recent engaged ticks. */
    public java.util.List<String> getTraceLines() {
        return java.util.List.copyOf(trace);
    }

    /**
     * Attack charge read when the most recent swing was queued. The engine
     * resets the charge the moment the attack lands, so a damage-event hook
     * cannot measure it; this is the only honest reading of what the swing had.
     */
    public float getLastSwingCharge() {
        return lastSwingCharge;
    }

    /**
     * Executes the melee pass for one bot for this tick.
     *
     * @param self      the bot's live player entity
     * @param state     this tick's perception snapshot
     * @param inventory this tick's inventory snapshot
     * @param selfTeam  the bot's scoreboard team name ({@code ""} for none)
     * @param decision  this tick's decision snapshot
     * @param actuator  the bot's actuator
     * @param shieldRaised   the bot's own guard is up (engine truth)
     * @param breakWindow    the shield-break sequence has committed the axe swing
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean shieldRaised,
                     boolean breakWindow,
                     boolean crystalQueued,
                     double crystalDamage) {
        if (self == null || self.isRemoved() || state == null || decision == null || actuator == null) {
            disengage(actuator);
            return;
        }
        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        boolean engageIntent = winner == GoalType.MELEE_ENGAGE;
        boolean breakIntent = winner == GoalType.SHIELD_BREAK;
        boolean explosiveIntent = winner == GoalType.EXPLOSIVE_ASSAULT;
        // EMERGENCY_SURVIVAL wins at point-blank with a full swing ready; the
        // escape pass owns movement, but the sword must still swing.
        boolean emergencyIntent = winner == GoalType.EMERGENCY_SURVIVAL;
        // SUSTAIN eats mid-brawl: the bite owns the mainhand while it runs, but
        // the 20-tick post-bite cooldown is free damage at sword range.
        boolean sustainIntent = winner == GoalType.SUSTAIN;
        if (!engageIntent && !breakIntent && !explosiveIntent && !emergencyIntent
                && !sustainIntent) {
            disengage(actuator);
            return;
        }
        boolean guardWindow = breakWindow;

        if (jumpCooldownTicks > 0) jumpCooldownTicks--;

        // The hazard pass owns the aim on any tick where it queued actions;
        // the escape pass owns movement in emergencies. A rotation write here
        // would silently undo the crystal placement and a walk would undo the
        // panic pearl.
        if ((explosiveIntent || emergencyIntent) && !actuator.getActionQueue().isEmpty()) {
            bcGate.reset();
            return;
        }

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null ? null : self.getEntityWorld().getEntityById(targetObs.entityId());
        boolean targetValid = target != null && !target.isRemoved() && target.isAlive();

        Vec3d aimPoint = targetValid
                ? target.getPos().add(0.0, target.getHeight() * 0.5, 0.0)
                : self.getEyePos();
        // Eye to body centre, the same span vanilla measures before the reach
        // check and the same one the ranged controller uses.
        double distance = targetValid ? self.getEyePos().distanceTo(aimPoint) : Double.MAX_VALUE;

        if (targetValid) {
            humanizer.observeTarget(target.getId());
        } else {
            // A brief line-of-sight blink must not reset the reaction delay; the
            // humanizer keeps the timer for its grace window and only then drops
            // the target.
            humanizer.targetLost();
        }
        boolean humanized = !humanizer.isPerfect();
        // The gate sees every engaged tick, including ones where the rule does
        // not swing, because the trainer saw a continuous tick sequence.
        boolean bcAllowsAttack = engageIntent
                && bcGate.observeAndAllow(self,
                        target instanceof ServerPlayerEntity playerTarget ? playerTarget : null);

        double facingDot = 1.0;
        RotationMath.Rotation trueRotation = null;
        RotationMath.Rotation aimRotation = null;
        if (targetValid) {
            trueRotation = RotationMath.lookAt(self.getEyePos(), aimPoint);
            if (!engaged) {
                // Start the engagement from where the body already points. The
                // previous goal may have left the bot looking anywhere.
                aimYaw = actuator.getRotation().getYaw();
                aimPitch = actuator.getRotation().getPitch();
            }
            // A target inside swing range orbits faster than a walking turn:
            // recorded practice fights showed in-reach aim valid only 5-25% of
            // ticks against a jumping opponent, so the bots approached and
            // never swung. Close quarters get a fast flick, not a snap.
            RotationConstraints limits = distance <= CLOSE_AIM_RANGE
                    ? CLOSE_TURN
                    : RotationConstraints.HUMAN_DEFAULT;
            aimYaw = RotationMath.stepAngle(aimYaw, trueRotation.yaw(),
                    limits.maxYawSpeed());
            aimPitch = RotationMath.stepPitch(aimPitch, trueRotation.pitch(),
                    limits.maxPitchSpeed());
            // Tremor is hand noise on top of the gross turn. Stepping toward the
            // jittered angle instead low-passed the aim error away: a 10 degree
            // novice filtered down to a degree or two and never missed.
            aimRotation = humanized
                    ? humanizer.jitter(new RotationMath.Rotation(aimYaw, aimPitch))
                    : new RotationMath.Rotation(aimYaw, aimPitch);
            Vec3d toTarget = aimPoint.subtract(self.getEyePos());
            facingDot = toTarget.lengthSquared() < 1.0e-8
                    ? 1.0
                    : RotationMath.toDirectionVector(aimRotation.yaw(), aimRotation.pitch())
                            .dotProduct(toTarget.normalize());
        }

        double targetArmor = targetValid && target instanceof LivingEntity living
                ? living.getArmor() : 0.0;
        boolean targetBlocking = targetValid && target instanceof LivingEntity living
                && living.isBlocking();
        int breachSlot = findBreachSlot(self);
        MeleeFacts facts = new MeleeFacts(
                targetValid,
                distance,
                facingDot,
                self.getAttackCooldownProgress(0.5f),
                self.isOnGround(),
                !self.isOnGround() && self.fallDistance > 0.0,
                targetValid && DamageWindowSolver.windowOpen(target.timeUntilRegen),
                hasMeleeWeapon(inventory),
                friendlyInCone(self, state, selfTeam),
                jumpCooldownTicks,
                targetArmor,
                breachSlot,
                targetObs != null && targetObs.isVisible());

        MeleeCadence cadence = humanizer.cadence();
        // Only a guard raised from the mainhand blocks the swing. Read the
        // engine's active hand: an offhand shield also present in the hotbar
        // must not make a mainhand guard look like an offhand one.
        boolean guardOccupiesMainhand = shieldRaised && self.getActiveHand() == Hand.MAIN_HAND;
        MeleePlan plan = MeleeRhythmSolver.solve(facts, latch, guardOccupiesMainhand, guardWindow, cadence);

        boolean whiff = false;
        if (humanized && !humanizer.reactionReady()) {
            if (plan.attack() || plan.jump()) {
                reactionSuppressedTicks++;
            }
            plan = suppressSwing(plan);
        } else if (humanized && plan.attack() && targetValid) {
            Vec3d shot = RotationMath.toDirectionVector(aimRotation.yaw(), aimRotation.pitch());
            boolean aimed = AimPrecision.hits(self.getEyePos(), shot, target.getBoundingBox());
            boolean forced = humanizer.rollMiss();
            if (!aimed || forced) {
                if (!aimed) aimMisses++;
                if (forced) forcedMisses++;
                plan = suppressSwing(plan);
                whiff = true;
            }
        }

        // The cloned head only covers MELEE_ENGAGE; shield-break and explosive
        // swings have no training signal and must stay rule-only.
        if (plan.attack() && engageIntent && !bcAllowsAttack) {
            plan = suppressSwing(plan);
            bcVetoes++;
        }

        MeleeFootworkPlan footwork = solveFootwork(self, trueRotation, distance, plan.forward(),
                target instanceof net.minecraft.entity.LivingEntity living && living.isBlocking());

        lastPlan = plan;
        lastFootwork = footwork;
        lastTargetName = targetObs != null ? targetObs.username() : "";
        recordTrace(self, target, facts, plan, footwork, shieldRaised, guardWindow, whiff);

        if (targetValid && aimRotation != null) {
            // The step already happened above; writing the stepped value keeps
            // the body and the swing gate in agreement for this tick.
            actuator.snapTo(aimRotation.yaw(), aimRotation.pitch());
        }
        if (!emergencyIntent) {
            if (sustainIntent) {
                // Navigation owns the retreat here. Writing a clean stop keeps
                // the previous retreat pulse from running on after the standoff
                // opens; navigation writes again on top when it has a goal.
                actuator.setMovementIntent(MovementIntent.NONE);
            } else {
                // Reached only when the hazard pass queued no action this tick
                // (or the goal is not explosive), so melee owns spacing:
                // without this the bot would freeze at swing range whenever the
                // scan found no viable blast.
                actuator.setMovementIntent(new MovementIntent(
                        footwork.forward(), footwork.strafe(), plan.sprint(), false, false));

                if (plan.jump()) {
                    actuator.requestJump();
                    jumpCooldownTicks = MeleeRhythm.JUMP_COOLDOWN_TICKS;
                    jumps++;
                } else if (footwork.jump() && jumpCooldownTicks <= 0) {
                    actuator.requestJump();
                    jumpCooldownTicks = MeleeRhythm.JUMP_COOLDOWN_TICKS;
                    jumps++;
                    comboBreakJumps++;
                }
            }
        }
        // Vanilla only applies the axe's shield-disable window when the
        // mainhand stack is the active one. An offhand guard keeps
        // isUsingItem() true, so the swing lands but never disables. Drop the
        // guard on this tick only, immediately before the swing; the defense
        // pass raises it again next tick.
        if (guardWindow && plan.attack() && targetValid
                && self.isUsingItem() && self.getActiveHand() == Hand.OFF_HAND
                && !actuator.getActionQueue().hasPendingSlotSelection()) {
            actuator.clearActiveItem();
        }
        // The hazard pass runs before this one, so a crystal it placed or
        // punched this tick is due to detonate next tick. Swinging now would
        // close the window the blast is about to spend and vanilla would
        // discard the blast: one damage instance per window. The crystal yields
        // only the tick it is queued, never a held one, so this cannot turn
        // into a wait that loses sword damage.
        boolean crystalOwnsWindow = plan.attack() && targetValid
                && DamageWindowSolver.crystalOutranksMelee(
                    target.timeUntilRegen, crystalQueued, crystalDamage, MELEE_WINDOW_DAMAGE);
        if (crystalOwnsWindow) {
            windowYields++;
        }

        boolean breachSwap = plan.attack() && targetValid && !crystalOwnsWindow
                && BreachSwapSolver.swap(facts.targetArmor(), facts.breachSlot(),
                    facts.charge(), guardWindow, targetBlocking);
        if (plan.attack() && targetValid && !crystalOwnsWindow
                && (breachSwap
                    ? actuator.attackAfterSwappingTo(facts.breachSlot(), target)
                    : actuator.attack(target))) {
            latch.onAttack();
            swings++;
            if (breachSwap) breachSwaps++;
            lastSwingCharge = facts.charge();
            recordSwingTick(self);
            minSwingCharge = Math.min(minSwingCharge, facts.charge());
            if (plan.critExpected()) critSwings++;
            if (plan.sprint()) sprintSwings++;
            if (guardWindow) guardSwings++;
        }
        if (whiff) {
            actuator.swingHand(Hand.MAIN_HAND);
            latch.onAttack();
            whiffs++;
            lastSwingCharge = facts.charge();
            recordSwingTick(self);
            minSwingCharge = Math.min(minSwingCharge, facts.charge());
        }
        if (plan.friendlySuppressed()) friendlySuppressedTicks++;

        if (footwork.strafe() != 0.0f) strafeTicks++;
        if (footwork.circling()) circlingTicks++;
        if (footwork.wallGuard()) wallGuardTicks++;
        if (footwork.comboBreak()) comboBreakTicks++;
        footworkTicks++;

        engaged = true;
        wasEngaged = true;
    }

    /**
     * Builds this tick's footwork facts from four one-step block probes and
     * runs the pure solver.
     *
     * <p>The probe direction is the un-jittered look at the target: humanizer
     * aim noise is a few degrees, but wall sides are discrete, and a noisy yaw
     * could flip left and right between ticks.
     */
    private MeleeFootworkPlan solveFootwork(ServerPlayerEntity self,
                                            RotationMath.Rotation trueRotation,
                                            double distance,
                                            float rhythmForward,
                                            boolean targetBlocking) {
        ServerWorld world = (ServerWorld) self.getEntityWorld();
        Vec3d feet = self.getPos();
        Vec3d forward = trueRotation == null
                ? RotationMath.toDirectionVector(self.getYaw(), 0.0f)
                : RotationMath.toDirectionVector(trueRotation.yaw(), 0.0f);
        Vec3d left = new Vec3d(forward.z, 0.0, -forward.x);

        BlockPos ceiling = BlockPos.ofFloored(feet.add(0.0, 2.0, 0.0));
        MeleeFootworkFacts facts = new MeleeFootworkFacts(
                distance,
                targetBlocking,
                self.isOnGround(),
                self.hurtTime,
                blockedAt(world, feet, forward.multiply(-1.0)),
                blockedAt(world, feet, left),
                blockedAt(world, feet, left.multiply(-1.0)),
                world.getBlockState(ceiling).isSolidBlock(world, ceiling),
                footworkTicks,
                rhythmForward);
        return MeleeFootworkSolver.solve(facts);
    }

    /**
     * One-step wall probe from the bot's feet. Feet or head level being a full
     * solid block counts as a wall; a fence, slab or trapdoor does not.
     */
    private static boolean blockedAt(ServerWorld world, Vec3d from, Vec3d direction) {
        BlockPos feet = BlockPos.ofFloored(from.add(direction.multiply(MeleeFootwork.PROBE_DISTANCE)));
        BlockPos head = feet.up();
        return world.getBlockState(feet).isSolidBlock(world, feet)
                || world.getBlockState(head).isSolidBlock(world, head);
    }

    /**
     * Friendly-fire guard: a non-hostile player within swing range inside the
     * look cone (dot >= 0.5, i.e. +/-60 degrees) blocks swings and jumps.
     */
    private static boolean friendlyInCone(ServerPlayerEntity self, WorldState state, String selfTeam) {
        double coneSq = MeleeRhythm.FRIENDLY_CONE_RANGE * MeleeRhythm.FRIENDLY_CONE_RANGE;
        Vec3d look = self.getRotationVec(1.0f);

        for (PlayerObservation other : state.players().values()) {
            if (other.entityId() == self.getId()) continue;
            if (GoalContextFactory.isHostile(other.teamName(), selfTeam)) continue;
            if (other.squaredDistance() > coneSq) continue;

            Vec3d otherCenter = other.base().pos().add(0.0, other.base().height() * 0.5, 0.0);
            Vec3d direction = otherCenter.subtract(self.getEyePos());
            if (direction.lengthSquared() < 1.0e-8) return true;
            if (look.dotProduct(direction.normalize()) >= MeleeRhythm.FRIENDLY_CONE_DOT) return true;
        }
        return false;
    }

    private static boolean hasMeleeWeapon(InventorySnapshot inventory) {
        return inventory != null
                && inventory.mainHand().capabilities().contains(ItemCapability.MELEE_STRIKE);
    }

    /** First hotbar stack whose data components carry Breach, never its name. */
    private static int findBreachSlot(ServerPlayerEntity self) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = self.getInventory().getStack(slot);
            if (stack.isEmpty()) continue;
            ItemEnchantmentsComponent enchantments = stack.get(DataComponentTypes.ENCHANTMENTS);
            if (enchantments == null) continue;
            int level = enchantments.getEnchantments().stream()
                    .filter(entry -> entry.getKey().map(Enchantments.BREACH::equals).orElse(false))
                    .mapToInt(enchantments::getLevel)
                    .max()
                    .orElse(0);
            if (level > 0) return slot;
        }
        return -1;
    }

    /** Clears the swing but keeps spacing and sprint intent intact. */
    private static MeleePlan suppressSwing(MeleePlan plan) {
        return new MeleePlan(plan.forward(), plan.sprint(), false, false, false, plan.friendlySuppressed());
    }

    private void disengage(PrimeBotActuator actuator) {
        engaged = false;
        latch.reset();
        jumpCooldownTicks = 0;
        footworkTicks = 0;
        humanizer.clearTarget();
        bcGate.reset();
        if (wasEngaged && actuator != null) {
            actuator.stopMoving();
        }
        wasEngaged = false;
    }

    /**
     * Drops the melee latch without touching movement inputs. Used when the
     * mace controller takes ownership; the mace plan already wrote this tick's
     * movement, and a stop here would erase it.
     */
    public void suspend() {
        engaged = false;
        wasEngaged = false;
        latch.reset();
        jumpCooldownTicks = 0;
        footworkTicks = 0;
        humanizer.clearTarget();
        bcGate.reset();
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public boolean isEngaged() { return engaged; }

    public long getSwings() { return swings; }

    /** Swings that used the same-tick Breach swap instead of a plain attack. */
    public long getBreachSwaps() { return breachSwaps; }

    public long getCritSwings() { return critSwings; }

    public long getSprintSwings() { return sprintSwings; }

    /** Swings taken inside a shield-break guard window (the axe hits). */
    public long getGuardSwings() { return guardSwings; }

    public long getJumps() { return jumps; }

    /** Real arm swings that were deliberately aimed away or forced to miss. */
    public long getWhiffs() { return whiffs; }

    public long getAimMisses() { return aimMisses; }

    public long getForcedMisses() { return forcedMisses; }

    public long getReactionSuppressedTicks() { return reactionSuppressedTicks; }

    public HumanizationSettings getHumanization() { return humanizer.settings(); }

    public long getFriendlySuppressedTicks() { return friendlySuppressedTicks; }

    /** Swings the rule asked for but the cloned attack head refused. */
    public long getBcVetoes() { return bcVetoes; }

    /** Ticks that carried a non-zero strafe input. */
    public long getStrafeTicks() { return strafeTicks; }

    /** Ticks the orbit rule produced the strafe. */
    public long getCirclingTicks() { return circlingTicks; }

    /** Ticks a wall flipped or stopped the requested movement. */
    public long getWallGuardTicks() { return wallGuardTicks; }

    /** Ticks a hurt marker inside range produced a retreat. */
    public long getComboBreakTicks() { return comboBreakTicks; }

    /** Combo-break jumps actually applied (not swallowed by the jump cooldown). */
    public long getComboBreakJumps() { return comboBreakJumps; }

    public MeleeFootworkPlan getLastFootwork() { return lastFootwork; }

    public float getMinSwingCharge() { return minSwingCharge; }

    public String getLastTargetName() { return lastTargetName; }

    public MeleePlan getLastPlan() { return lastPlan; }

    public int getJumpCooldownTicks() { return jumpCooldownTicks; }

    public boolean isSprintSuppressed() { return latch.isSuppressed(); }

    /** Drops all per-life state; call on destroy and respawn. */
    public void reset() {
        engaged = false;
        wasEngaged = false;
        latch.reset();
        jumpCooldownTicks = 0;
        swings = 0;
        breachSwaps = 0;
        critSwings = 0;
        sprintSwings = 0;
        guardSwings = 0;
        jumps = 0;
        whiffs = 0;
        aimMisses = 0;
        forcedMisses = 0;
        reactionSuppressedTicks = 0;
        friendlySuppressedTicks = 0;
        bcVetoes = 0;
        strafeTicks = 0;
        circlingTicks = 0;
        wallGuardTicks = 0;
        comboBreakTicks = 0;
        comboBreakJumps = 0;
        footworkTicks = 0;
        minSwingCharge = 1.0f;
        lastSwingCharge = -1.0f;
        lastTargetName = "";
        lastPlan = MeleePlan.IDLE;
        lastFootwork = MeleeFootworkPlan.IDLE;
        trace.clear();
        swingTicks.clear();
        humanizer.reset();
    }
}
