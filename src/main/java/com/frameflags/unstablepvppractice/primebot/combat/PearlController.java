package com.frameflags.unstablepvppractice.primebot.combat;

import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.decision.ActionIntent;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.PracticeLearning;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.equipment.EquipmentSolver;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Offensive long-range pearl throw.
 *
 * <p>A pearl is a repositioning tool first, but past twelve blocks it is also
 * a free opener: it closes the gap without spending the elytra. The controller
 * throws while the decision winner is {@link GoalType#MACE_DIVE} or
 * {@link GoalType#PURSUIT}, the bot is grounded and not gliding, the mace
 * controller is idle, and the target is in clear line of sight. The 12-36 band
 * comes from the research notes; VexBot only gates its offensive throw on a
 * grounded target and a 44-tick cooldown. The line-of-sight gate is PrimeBot's
 * own addition: a pearl thrown through a wall is a wasted slot.
 *
 * <p>The 44-tick offensive cooldown doubles as a mace block: while the pearl is
 * in flight there is no point starting a dive, and the bot must not deploy an
 * elytra mid-throw.
 */
public final class PearlController {

    /** Research offensive pearl cooldown. */
    public static final int OFFENSIVE_COOLDOWN = 44;
    /** Below this distance a pearl is a waste of a slot. */
    public static final double MIN_OFFENSIVE_RANGE = 12.0;
    /** Above this distance the throw cannot reach the target. */
    public static final double MAX_OFFENSIVE_RANGE = 36.0;

    /** Pearl teleport costs health on landing: never throw at a lethal level. */
    private static final float PEARL_MIN_HEALTH = 5.0f;
    /** Only reset when the opponent is close enough to finish the bot. */
    private static final double RETREAT_THREAT_RANGE = 12.0;
    /** Minimum retreat threshold while being hit. */
    private static final float HURT_RETREAT_HEALTH = 16.0f;
    private static final int MAX_TRACE_LINES = 64;

    private int cooldownTicks;
    private long thrown;
    private long escapes;
    private String lastTargetName = "";
    private PearlTrajectory.Aim lastAim;
    private PearlTrajectory.Landing lastLanding;
    private final ArrayDeque<String> trace = new ArrayDeque<>();

    /**
     * Executes the pearl pass for one bot.
     *
     * @param self        live player entity
     * @param state       this tick's perception snapshot
     * @param inventory   this tick's inventory snapshot
     * @param selfTeam    the bot's scoreboard team name ({@code ""} for none)
     * @param decision    this tick's decision snapshot
     * @param actuator    the bot's actuator
     * @param maceEngaged the mace controller already owns this bot
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean maceEngaged) {
        if (cooldownTicks > 0) cooldownTicks--;
        if (self == null || self.isRemoved() || state == null
                || inventory == null || decision == null || actuator == null) {
            return;
        }
        if (maceEngaged) {
            return;
        }
        ActionIntent intent = decision.isEmpty() ? ActionIntent.IDLE : decision.plan().intent();
        if (intent == ActionIntent.ESCAPE_TELEPORT) {
            // Escape pearls are allowed airborne and gliding: throwing a pearl
            // is an ordinary item use in vanilla, and tickEscape validates the
            // landing column before throwing. The old grounded gate is why
            // recorded fights never escaped while gliding.
            tickEscape(self, state, inventory, selfTeam, actuator);
            return;
        }
        // Tactical retreat, independent of the winning goal: a low-health bot
        // that is being hit, one about to be landed on from above, or one with
        // a projectile on a collision course resets the fight with a pearl and
        // heals up. The landing damage makes this unsafe at or below
        // PEARL_MIN_HEALTH, and the cooldown bounds it.
        if (cooldownTicks <= 0
                && self.getHealth() > PEARL_MIN_HEALTH) {
            PlayerObservation threat = GoalContextFactory.selectHostileTarget(state, selfTeam);
            if (threat != null) {
                Entity threatEntity = self.getEntityWorld().getEntityById(threat.entityId());
                // Under active fire the retreat threshold gets a floor: a
                // sword exchange at 15 HP should still reset, even if the
                // learned pearl timing sits lower.
                float retreatHealth = (float) Math.max(
                        PracticeLearning.pearlRetreatHealth(), HURT_RETREAT_HEALTH);
                // Proactive reset: a low-health bot pearls out BEFORE the next
                // hit lands when the threat is already in striking distance,
                // instead of waiting to be hit first.
                boolean hurtRetreat = (self.hurtTime > 0
                        || threat.distance() <= RETREAT_THREAT_RANGE * 0.5)
                        && self.getHealth() <= retreatHealth
                        && threat.distance() <= RETREAT_THREAT_RANGE;
                boolean incomingDive = threatEntity != null && IncomingDive.predicts(
                        self.getX(), self.getY(), self.getZ(),
                        threatEntity.getX(), threatEntity.getY(), threatEntity.getZ(),
                        threatEntity.getVelocity().x,
                        threatEntity.getVelocity().y,
                        threatEntity.getVelocity().z);
                // The projectile sensor already predicts closest approach;
                // this is the first consumer that turns that prediction into
                // an escape instead of a severity number.
                boolean incomingProjectile = state.hasIncomingProjectiles();
                if (hurtRetreat || incomingDive || incomingProjectile) {
                    tickEscape(self, state, inventory, selfTeam, actuator);
                    return;
                }
            }
        }
        // The offensive pearl is a distance reset during a chase; it stays
        // grounded so the destination is a real landing, not a mid-air guess.
        if (!self.isOnGround() || self.isFallFlying()) {
            return;
        }
        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        if ((winner != GoalType.MACE_DIVE && winner != GoalType.PURSUIT) || cooldownTicks > 0) {
            return;
        }

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null
                ? null
                : self.getEntityWorld().getEntityById(targetObs.entityId());
        if (target == null || target.isRemoved() || !target.isAlive()) {
            return;
        }

        int pearlSlot = findPearl(inventory);
        if (pearlSlot < 0) {
            return;
        }

        Vec3d targetPos = target.getPos();
        double distance = self.getEyePos().distanceTo(
                targetPos.add(0.0, target.getHeight() * 0.5, 0.0));
        if (distance < MIN_OFFENSIVE_RANGE || distance > MAX_OFFENSIVE_RANGE) {
            return;
        }
        if (!targetObs.base().lineOfSightClear()) {
            return;
        }

        Vec3d eyePos = self.getEyePos();
        PearlTrajectory.Vec3 eye = new PearlTrajectory.Vec3(
                eyePos.x, eyePos.y, eyePos.z);
        PearlTrajectory.Vec3 feet = new PearlTrajectory.Vec3(
                targetPos.x, targetPos.y, targetPos.z);
        Vec3d velocity = target.getVelocity();
        PearlTrajectory.Vec3 leadVelocity = new PearlTrajectory.Vec3(
                velocity.x, velocity.y, velocity.z);
        Vec3d ownVelocity = self.getVelocity();
        PearlTrajectory.Vec3 throwerVelocity = new PearlTrajectory.Vec3(
                ownVelocity.x, ownVelocity.y, ownVelocity.z);
        PearlTrajectory.Aim aim = PearlTrajectory.aimAt(
                eye, feet, target.getHeight(), leadVelocity, throwerVelocity);

        actuator.snapTo(aim.yaw(), aim.pitch());
        actuator.holdInHand(pearlSlot, inventory.selectedHotbarSlot());
        actuator.useItem(Hand.MAIN_HAND);
        restoreWeapon(actuator, inventory, pearlSlot);
        lastAim = aim;
        lastLanding = PearlTrajectory.simulate(
                eye, aim.yaw(), aim.pitch(), throwerVelocity);
        lastTargetName = targetObs.username();
        cooldownTicks = OFFENSIVE_COOLDOWN;
        thrown++;
        recordTrace(distance, aim);
    }

    /**
     * Panic pearl: throws toward the farthest safe landing behind the bot.
     *
     * <p>The utility engine selected {@code EMERGENCY_SURVIVAL} because the
     * fight is lost; running on foot keeps the bot inside the enemy's reach,
     * while a pearl resets the distance in one tick. The throw is aimed at
     * candidate points behind the bot, and the first one whose landing column
     * is loaded, solid and dry wins.
     *
     * <p>shortcut: the flight model ignores collision on the way, so a wall
     * between the bot and the candidate still eats the pearl short. Upgrade to
     * a ray-marched arc if escapes start landing inside the enemy's reach.
     */
    private void tickEscape(ServerPlayerEntity self,
                            WorldState state,
                            InventorySnapshot inventory,
                            String selfTeam,
                            PrimeBotActuator actuator) {
        if (cooldownTicks > 0) {
            return;
        }
        int pearlSlot = findPearl(inventory);
        if (pearlSlot < 0) {
            return;
        }
        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        Entity target = targetObs == null
                ? null
                : self.getEntityWorld().getEntityById(targetObs.entityId());
        // Without a threat there is nothing to retreat from. The fall/lava
        // emergency with no bucket stays on the normal path; a straight-down
        // pearl clutch is not modelled yet.
        if (target == null || target.isRemoved() || !target.isAlive()) {
            return;
        }

        Vec3d eyePos = self.getEyePos();
        PearlTrajectory.Vec3 eye = new PearlTrajectory.Vec3(
                eyePos.x, eyePos.y, eyePos.z);
        Vec3d threatPos = target.getPos();
        PearlTrajectory.Vec3 threat = new PearlTrajectory.Vec3(
                threatPos.x, threatPos.y + target.getHeight() * 0.5, threatPos.z);
        Vec3d ownVelocity = self.getVelocity();
        PearlTrajectory.Vec3 throwerVelocity = new PearlTrajectory.Vec3(
                ownVelocity.x, ownVelocity.y, ownVelocity.z);

        for (PearlEscape.Candidate candidate : PearlEscape.candidates(eye, threat)) {
            if (!safeLanding((net.minecraft.server.world.ServerWorld) self.getEntityWorld(), candidate.point())) {
                continue;
            }
            // aimAt centres on feet + half the height, so shifting the feet
            // down by half a player height aims at the candidate itself.
            PearlTrajectory.Vec3 feet = new PearlTrajectory.Vec3(
                    candidate.point().x(),
                    candidate.point().y() - 0.9,
                    candidate.point().z());
            PearlTrajectory.Aim aim = PearlTrajectory.aimAt(
                    eye, feet, 1.8,
                    new PearlTrajectory.Vec3(0, 0, 0), throwerVelocity);

            actuator.snapTo(aim.yaw(), aim.pitch());
            actuator.holdInHand(pearlSlot, inventory.selectedHotbarSlot());
            actuator.useItem(Hand.MAIN_HAND);
            restoreWeapon(actuator, inventory, pearlSlot);
            lastAim = aim;
            lastLanding = PearlTrajectory.simulate(
                    eye, aim.yaw(), aim.pitch(), throwerVelocity);
            lastTargetName = targetObs.username();
            cooldownTicks = OFFENSIVE_COOLDOWN;
            escapes++;
            recordEscapeTrace(candidate, aim);
            return;
        }
    }

    /**
     * True when a pearl stopping at {@code point} would put the bot on solid,
     * non-liquid ground within two blocks. The point is chest height, so the
     * floor is expected one or two blocks down; anything deeper is a cliff and
     * the pearl would keep flying past the candidate.
     */
    private static boolean safeLanding(ServerWorld world, PearlTrajectory.Vec3 point) {
        BlockPos aim = BlockPos.ofFloored(point.x(), point.y(), point.z());
        if (!world.isChunkLoaded(aim)) {
            return false;
        }
        for (int dy = 1; dy <= 2; dy++) {
            BlockPos floor = aim.down(dy);
            BlockState state = world.getBlockState(floor);
            if (!state.isSolidBlock(world, floor)) {
                continue;
            }
            BlockPos feet = floor.up();
            BlockState atFeet = world.getBlockState(feet);
            BlockState atHead = world.getBlockState(feet.up());
            return atFeet.getFluidState().isEmpty()
                    && atHead.getFluidState().isEmpty()
                    && !atFeet.isSolidBlock(world, feet)
                    && !atHead.isSolidBlock(world, feet.up());
        }
        return false;
    }

    private void recordEscapeTrace(PearlEscape.Candidate candidate, PearlTrajectory.Aim aim) {
        trace.addLast(String.format(
                "escape at=(%.1f,%.1f,%.1f) fromThreat=%.2f yaw=%.1f pitch=%.1f miss=%.2f cd=%d",
                candidate.point().x(), candidate.point().y(), candidate.point().z(),
                candidate.distanceFromThreat(), aim.yaw(), aim.pitch(),
                aim.missDistance(), cooldownTicks));
        while (trace.size() > MAX_TRACE_LINES) {
            trace.removeFirst();
        }
    }

    private void recordTrace(double distance, PearlTrajectory.Aim aim) {
        trace.addLast(String.format(
                "dist=%.2f yaw=%.1f pitch=%.1f lead=(%.2f,%.2f,%.2f) flight=%d miss=%.2f cd=%d",
                distance, aim.yaw(), aim.pitch(),
                aim.leadPoint().x(), aim.leadPoint().y(), aim.leadPoint().z(),
                aim.flightTicks(), aim.missDistance(), cooldownTicks));
        while (trace.size() > MAX_TRACE_LINES) {
            trace.removeFirst();
        }
    }

    /**
     * Puts the best weapon back in hand after the throw.
     *
     * <p>Without this the pearl slot stays selected until another controller
     * happens to swap it, which is how a crystal kit held a pearl for most of
     * the fight. The throw action drains before this selection, so the pearl
     * still leaves the hand.
     */
    private static void restoreWeapon(PrimeBotActuator actuator, InventorySnapshot inventory,
                                      int pearlSlot) {
        int restore = EquipmentSolver.bestStrikeSlot(inventory);
        if (restore < 0) {
            return;
        }
        // Staging a backpack pearl swapped the held stack into the pearl's old
        // slot, so the weapon is no longer where the snapshot says it is. Swap
        // it back rather than selecting the slot that now holds the pearls.
        int target = pearlSlot >= 9 && restore == inventory.selectedHotbarSlot()
                ? pearlSlot : restore;
        actuator.holdInHand(target, inventory.selectedHotbarSlot());
    }

    private static int findPearl(InventorySnapshot inventory) {
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (descriptor.count() > 0
                    && descriptor.capabilities().contains(ItemCapability.MOBILITY_TELEPORT)) {
                return slot;
            }
        }
        return -1;
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    /** True while the offensive cooldown is still running. */
    public boolean isActive() {
        return cooldownTicks > 0;
    }

    public long getThrows() {
        return thrown;
    }

    /** Panic pearls thrown under {@code ESCAPE_TELEPORT}. */
    public long getEscapes() {
        return escapes;
    }

    public String getLastTargetName() {
        return lastTargetName;
    }

    public PearlTrajectory.Aim getLastAim() {
        return lastAim;
    }

    public PearlTrajectory.Landing getLastLanding() {
        return lastLanding;
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    /** Drops per-life state and counters; call on destroy and respawn. */
    public void reset() {
        cooldownTicks = 0;
        thrown = 0;
        escapes = 0;
        lastTargetName = "";
        lastAim = null;
        lastLanding = null;
        trace.clear();
    }
}
