package com.frameflags.unstablepvppractice.primebot.hazard;

import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.combat.DamageWindowSolver;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationMath;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySlot;
import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptorExtractor;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Executes the hazard solver's plan against a live server.
 *
 * <p>The bridge only translates. Every decision - which hazard, which base,
 * whether the blast fits the self-damage budget - is made by
 * {@link HazardSolver} from {@link HazardFacts}. This class scans the world
 * into those facts, aims at the block it wants to touch, and queues actuator
 * actions. It never writes movement, so navigation and melee own positioning.
 *
 * <p>Two details make the combo work in vanilla:
 *
 * <ul>
 *   <li>Placement clicks the <em>support</em> block's top face. Vanilla
 *       resolves a placement as {@code hit.blockPos.offset(side)}, so clicking
 *       the floor puts obsidian, a web or an anchor into the cell above it,
 *       and clicking the obsidian puts the crystal on top.</li>
 *   <li>A crystal is an entity, not a block. The placement action returns
 *       before the entity exists, so the controller remembers the base and
 *       attacks whatever crystal appears over it once the attack is off
 *       cooldown and in reach.</li>
 * </ul>
 *
 * <p>Line-of-sight is a real {@code World.raycast} per blast sample. The only
 * ignored hit is the hazard's own cell: an anchor block is removed before its
 * explosion runs, and ignoring the crystal's air cell is a no-op.
 *
 * <p>Idle scans are spaced ({@link #SCAN_INTERVAL} ticks, eight bases, 90 rays
 * each) because this is the most expensive controller in the tick. A
 * successful world write shortens the next scan to
 * {@link #ACTION_COOLDOWN}, so the next step of a combo does not wait out
 * the idle interval. The bot's own armor is not modelled, so predicted self
 * damage is the unarmored upper bound.
 */
public final class HazardController {

    /** Ticks between two idle fact scans. */
    public static final int SCAN_INTERVAL = 10;
    /**
     * Ticks between two executed world writes.
     *
     * <p>Four ticks is the vanilla client's own item-use throttle:
     * {@code MinecraftClient.doItemUse} sets {@code itemUseCooldown = 4} and
     * refuses the next use until it drains. Pacing actions any slower than a
     * real client is a self-imposed handicap, and any faster is a rate no
     * legitimate player has.
     */
    public static final int ACTION_COOLDOWN = 4;
    /** Vanilla survival reach from the eye to the clicked block. */
    public static final double PLACE_REACH = 4.0;
    /** A crystal must be this close to be punched. */
    public static final double CRYSTAL_ATTACK_RANGE = 4.0;
    /** Base candidates kept per scan, closest to the target first. */
    public static final int MAX_BASES = 8;
    /** Placement scan radius around the target's feet block. */
    public static final int BASE_SCAN_RADIUS = 3;
    /** Ticks a placed crystal may wait for the attack before it is abandoned. */
    public static final int CRYSTAL_TIMEOUT = 100;
    /** Ticks a placed anchor may wait for its cycle before it is abandoned. */
    public static final int ANCHOR_TIMEOUT = 240;
    private static final int MAX_TRACE_LINES = 64;
    private static final ItemDescriptorExtractor ITEM_EXTRACTOR = ItemDescriptorExtractor.defaults();

    private final HazardSolver solver = new HazardSolver();
    private final ArrayDeque<String> trace = new ArrayDeque<>();
    private boolean crystalQueuedThisTick;
    private double crystalDamageThisTick;

    private int scanCooldown;
    private int actionCooldown;
    private long scans;
    private long placements;
    private long detonations;
    private long denials;

    private String lastTargetName = "";
    private HazardPlan lastPlan = HazardPlan.none();
    /**
     * The last plan that actually executed, unlike {@link #lastPlan}, which the
     * anchor proof needs to stay "last scan". Tests that want to see the combo
     * that fired read this one.
     */
    private HazardPlan lastExecutedPlan = HazardPlan.none();

    private BlockPos pendingCrystal;
    private int pendingCrystalTicks;
    private int pendingCrystalAttempts;
    /**
     * True when this tick's placement queued its own punch. A crystal that is
     * gone next tick is then the blast we wanted, not a failed placement.
     */
    private boolean pendingCrystalPopped;
    private int ownDetonationAge = CrystalPacingSolver.PLACEMENT_DELAY_TICKS;
    private BlockPos pendingAnchor;
    private int pendingAnchorTicks;

    /**
     * Runs the hazard pass for one bot.
     *
     * <p>A crystal we already placed is detonated even if the decision winner
     * has moved on: leaving live explosives next to the bot is worse than any
     * other play. Popping a favourable opponent crystal is the other exception;
     * planning and placing our own hazards still require
     * {@link GoalType#EXPLOSIVE_ASSAULT} to have won this tick.
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     InventorySnapshot inventory,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator) {
        // Cleared every tick: it answers "did a crystal take this tick's
        // damage window", which the melee pass reads after this pass returns.
        crystalQueuedThisTick = false;
        crystalDamageThisTick = 0.0;
        if (actionCooldown > 0) actionCooldown--;
        if (scanCooldown > 0) scanCooldown--;
        if (ownDetonationAge < CrystalPacingSolver.PLACEMENT_DELAY_TICKS) ownDetonationAge++;
        if (pendingAnchor != null && ++pendingAnchorTicks > ANCHOR_TIMEOUT) {
            clearPendingAnchor();
        }

        if (self == null || self.isRemoved() || state == null || inventory == null
                || decision == null || actuator == null) {
            return;
        }
        if (!self.isAlive() || self.checkFallFlying()) {
            return;
        }

        ServerWorld world = (ServerWorld) self.getEntityWorld();
        if (pendingCrystal != null) {
            tickPendingCrystal(self, world, inventory, state, selfTeam, decision, actuator);
            return;
        }

        // Denial runs on any goal: a live opponent crystal is a threat even
        // when the bot is eating or closing to melee. The cooldown and regen
        // checks are repeated here because the entity scan costs real rays;
        // CrystalDenialSolver stays the single source of truth for the gate.
        if (actionCooldown == 0 && CrystalPacingSolver.allowsPlacement(ownDetonationAge)
                && tryDenyCrystal(self, world, state, selfTeam, actuator)) {
            return;
        }

        GoalType winner = decision.isEmpty() ? GoalType.IDLE : decision.winner();
        if (winner != GoalType.EXPLOSIVE_ASSAULT || actionCooldown > 0 || scanCooldown > 0) {
            return;
        }
        scanCooldown = SCAN_INTERVAL;

        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        if (targetObs == null) return;
        Entity target = world.getEntityById(targetObs.entityId());
        if (target == null || target.isRemoved() || !target.isAlive()) return;

        HazardFacts facts = buildFacts(self, world, inventory, target, targetObs);
        HazardPlan plan = solver.solve(facts, worldOcclusion(world, self));
        scans++;
        lastPlan = plan;
        lastTargetName = targetObs.username();
        if (plan.isNone()) {
            return;
        }

        // A crystal punched into the window opened by the bot's own blast
        // deals nothing. Spend those ticks on anything else and place the
        // follow-up fresh once the window closes (live: the second placement
        // came three ticks after the first blast and dealt zero).
        if (plan.action() == HazardAction.PLACE_CRYSTAL
                && !CrystalPacingSolver.allowsPlacement(ownDetonationAge)) {
            scanCooldown = CrystalPacingSolver.PLACEMENT_DELAY_TICKS - ownDetonationAge;
            return;
        }

        // The pacing gate above only knows about the bot's own blast. Any other
        // hit leaves the target inside the same window - a sword swing, its own
        // totem popping, a blast the opponent set off - and a crystal placed
        // there is detonated two ticks later into a window that discards it
        // (recorded: 0 damage over 13 in-window placements). Wait on the
        // placement, never on the placed crystal: a crystal held in the open is
        // denied, which is how the earlier hold gate lost its damage.
        if (plan.action() == HazardAction.PLACE_CRYSTAL
                && plan.predictedTargetDamage() > 0.0
                && !DamageWindowSolver.mayPlaceCrystal(targetRegenTicks(target))) {
            trace.addLast("window closed regen=" + targetRegenTicks(target)
                + " dmg=" + plan.predictedTargetDamage());
            scanCooldown = Math.max(1, DamageWindowSolver.ticksUntilOpen(targetRegenTicks(target)));
            return;
        }

        if (execute(self, world, inventory, actuator, plan)) {
            lastPlan = plan;
            lastExecutedPlan = plan;
            actionCooldown = ACTION_COOLDOWN;
            // Obsidian to crystal is two writes in one combo, not two
            // independent decisions; waiting out SCAN_INTERVAL here leaves
            // the base standing in the open for a free hit.
            scanCooldown = Math.min(scanCooldown, ACTION_COOLDOWN);
            recordTrace(plan);
        }
    }

    // ── Fact assembly ───────────────────────────────────────────────────

    private HazardFacts buildFacts(ServerPlayerEntity self,
                                   ServerWorld world,
                                   InventorySnapshot inventory,
                                   Entity target,
                                   PlayerObservation targetObs) {
        BlockPos feet = BlockPos.ofFloored(target.getPos());
        BlockPos head = feet.up();

        int anchorSlot = slotOf(inventory, Items.RESPAWN_ANCHOR);
        int glowstoneSlot = slotOf(inventory, Items.GLOWSTONE);

        // A respawn anchor only explodes where vanilla says it is not usable.
        // The fact is dimension-aware (Nether sets a spawn instead), so the
        // solver never plans a cycle that cannot fire. Evaluated at the bot,
        // which is within reach of any anchor it can place or touch.
        boolean anchorDetonates = !RespawnAnchorBlock.isNether(world);

        HazardCandidate anchorPos = null;
        int anchorCharges = 0;
        if (pendingAnchor != null) {
            BlockState state = world.getBlockState(pendingAnchor);
            if (!state.isOf(Blocks.RESPAWN_ANCHOR)) {
                clearPendingAnchor();
            } else if (RespawnAnchorBlock.isNether(world)) {
                // The bot crossed into a dimension where the anchor is a
                // spawn point; drop it now instead of waiting out the timeout.
                clearPendingAnchor();
            } else {
                anchorCharges = state.get(RespawnAnchorBlock.CHARGES);
                anchorPos = new HazardCandidate(
                    pendingAnchor.getX(), pendingAnchor.getY(), pendingAnchor.getZ(), false);
            }
        }

        boolean feetReplaceable = isReplaceableCell(world, feet)
                && isReplaceableCell(world, head)
                && world.getBlockState(feet.down()).isSolidBlock(world, feet.down());

        // The solver prices the target bare but the self against a real health
        // budget, so the self numbers come from the live entity. Blast
        // protection is the explosion damage type, not generic protection.
        float armor = self.getArmor();
        float toughness = (float) self.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
        float protection = EnchantmentHelper.getProtectionAmount(
            world, self, world.getDamageSources().explosion(null, null));

        // Only the offhand totem is consumed by the killing blow; a totem in
        // the backpack does not protect, so the fact must not come from the
        // union of all capabilities.
        boolean selfDeathProtection =
            inventory.offhand().capabilities().contains(ItemCapability.DEATH_PROTECTION);

        // The totem-trade gate needs the target's real reduction: the bare
        // estimate treats armour as if it did not exist and calls survivors
        // dead.
        float targetArmor = 0.0f;
        float targetToughness = 0.0f;
        float targetProtection = 0.0f;
        float targetAbsorption = 0.0f;
        boolean targetDeathProtection = false;
        if (target instanceof LivingEntity living) {
            targetArmor = living.getArmor();
            targetToughness = (float) living.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
            targetProtection = EnchantmentHelper.getProtectionAmount(
                world, living, world.getDamageSources().explosion(null, null));
            targetAbsorption = living.getAbsorptionAmount();
            // Vanilla's totem saves from either hand, so classify both hands.
            targetDeathProtection = hasDeathProtection(living.getMainHandStack(), InventorySlot.main(0))
                || hasDeathProtection(living.getOffHandStack(), InventorySlot.offhand());
        }

        return new HazardFacts(
            blastTarget(self, self.getHealth()),
            armor, toughness, protection, selfDeathProtection,
            blastTarget(target, targetObs.health()),
            targetArmor, targetToughness, targetProtection,
            targetDeathProtection, targetAbsorption,
            targetObs.isVisible(),
            slotOf(inventory, Items.END_CRYSTAL) >= 0,
            slotOf(inventory, Items.OBSIDIAN) >= 0,
            anchorSlot >= 0 && glowstoneSlot >= 0,
            glowstoneSlot >= 0,
            slotOf(inventory, Items.COBWEB) >= 0,
            slotOf(inventory, Items.LAVA_BUCKET) >= 0,
            feet.getX(), feet.getY(), feet.getZ(),
            feetReplaceable,
            world.getBlockState(feet).isOf(Blocks.COBWEB),
            anchorDetonates,
            anchorPos, anchorCharges,
            scanBases(world, self, feet), hasWebEscape(inventory));
    }

    private static BlastTarget blastTarget(Entity entity, float health) {
        Box box = entity.getBoundingBox();
        Vec3d pos = entity.getPos();
        return new BlastTarget(
            pos.x, pos.y, pos.z,
            box.minX, box.minY, box.minZ,
            box.maxX, box.maxY, box.maxZ,
            health);
    }

    /** Component/tag classification of a held totem, never an item-name match. */
    private static boolean hasDeathProtection(ItemStack stack, InventorySlot slot) {
        return ITEM_EXTRACTOR.extract(stack, slot)
            .capabilities().contains(ItemCapability.DEATH_PROTECTION);
    }

    /**
     * Candidate rule: a cell the bot can turn into a hazard block.
     *
     * <p>An obsidian or bedrock block is already a crystal base. Any other
     * candidate must be replaceable, sit on a solid block, and have a clear
     * cell above it, because the two-step crystal combo puts obsidian in the
     * candidate and the crystal on top. Existing obsidian is skipped for
     * anchors by the solver; the anchor goes in the candidate cell itself.
     */
    private List<HazardCandidate> scanBases(ServerWorld world, ServerPlayerEntity self, BlockPos center) {
        Vec3d eye = self.getEyePos();
        List<HazardCandidate> found = new ArrayList<>();
        for (int dx = -BASE_SCAN_RADIUS; dx <= BASE_SCAN_RADIUS; dx++) {
            for (int dz = -BASE_SCAN_RADIUS; dz <= BASE_SCAN_RADIUS; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    // Our pending anchor is non-replaceable, but the cell above
                    // it is a legal fresh candidate: placing obsidian there
                    // buries the anchor we are about to charge (seen live at
                    // (26,-62,-74) / (26,-61,-74)). Skip both.
                    if (pendingAnchor != null
                            && (pos.equals(pendingAnchor) || pos.equals(pendingAnchor.up()))) {
                        continue;
                    }
                    BlockState state = world.getBlockState(pos);
                    boolean existingBase = state.isOf(Blocks.OBSIDIAN) || state.isOf(Blocks.BEDROCK);
                    if (!existingBase && !state.isReplaceable()) continue;
                    // A future obsidian or anchor needs a solid block to sit
                    // on; without this the solver can rank a floating cell the
                    // placement raycast will never hit.
                    if (!existingBase && !world.getBlockState(pos.down()).isSolidBlock(world, pos.down())) {
                        continue;
                    }
                    if (!isCrystalClear(world, pos)) continue;
                    BlockPos clicked = existingBase ? pos : pos.down();
                    if (!withinReach(eye, clicked)) continue;
                    found.add(new HazardCandidate(pos.getX(), pos.getY(), pos.getZ(), existingBase));
                }
            }
        }
        found.sort(Comparator.comparingDouble(candidate -> squaredDistance(candidate, center)));
        return found.size() > MAX_BASES ? List.copyOf(found.subList(0, MAX_BASES)) : found;
    }

    /**
     * Vanilla's own crystal gate: air above, and the exact entity volume
     * {@code EndCrystalItem.useOnBlock} rejects against.
     *
     * <p>{@code local5 = context.getBlockPos().up()}, then
     * {@code Box(local5.x, local5.y, local5.z, local5.x+1, local5.y+2, local5.z+1)}
     * - that is {@code [base.y+1, base.y+3]}, one block higher than this check
     * used to test, and vanilla keeps every non-spectator entity rather than
     * only live ones. Asking a nearby question instead of vanilla's question
     * is what let the bot plan placements vanilla silently refused (39/39
     * silent attempts in the retry-gate measurement).
     */
    private static boolean isCrystalClear(ServerWorld world, BlockPos pos) {
        if (!world.getBlockState(pos.up()).isAir()) return false;
        Box box = new Box(
            pos.getX(), pos.getY() + 1.0, pos.getZ(),
            pos.getX() + 1.0, pos.getY() + 3.0, pos.getZ() + 1.0);
        return world.getOtherEntities(null, box).isEmpty();
    }

    private static boolean isReplaceableCell(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isAir() || state.isReplaceable();
    }

    private static boolean withinReach(Vec3d eye, BlockPos pos) {
        return eye.squaredDistanceTo(Vec3d.ofCenter(pos)) <= PLACE_REACH * PLACE_REACH;
    }

    private static double squaredDistance(HazardCandidate candidate, BlockPos center) {
        double dx = candidate.x() + 0.5 - (center.getX() + 0.5);
        double dy = candidate.y() + 0.5 - (center.getY() + 0.5);
        double dz = candidate.z() + 0.5 - (center.getZ() + 0.5);
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * One ray per blast sample. A hit on the hazard's own block is ignored:
     * anchors are removed before the explosion, and the crystal origin cell
     * is air.
     */
    private static BlastOcclusion worldOcclusion(ServerWorld world, ServerPlayerEntity self) {
        return (sampleX, sampleY, sampleZ, sourceX, sourceY, sourceZ) -> {
            Vec3d start = new Vec3d(sampleX, sampleY, sampleZ);
            Vec3d end = new Vec3d(sourceX, sourceY, sourceZ);
            BlockHitResult hit = world.raycast(new RaycastContext(
                start, end,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                self));
            if (hit.getType() != HitResult.Type.BLOCK) return false;
            return !hit.getBlockPos().equals(BlockPos.ofFloored(sourceX, sourceY, sourceZ));
        };
    }

    /**
     * Pops a live crystal that hurts the opponent more than the bot.
     *
     * <p>The scan is bounded by attack reach and only runs when the action and
     * regen gates are already clear, so a fight without crystals costs no rays.
     * Each surviving candidate pays for one occlusion model per body. The
     * target body comes from perception, the solver never reads the world.
     */
    private boolean tryDenyCrystal(ServerPlayerEntity self,
                                   ServerWorld world,
                                   WorldState state,
                                   String selfTeam,
                                   PrimeBotActuator actuator) {
        PlayerObservation targetObs = GoalContextFactory.selectHostileTarget(state, selfTeam);
        if (targetObs == null) return false;
        Entity target = world.getEntityById(targetObs.entityId());
        if (target == null || target.isRemoved() || !target.isAlive()) return false;

        Vec3d eye = self.getEyePos();
        Box box = new Box(
            eye.x - CRYSTAL_ATTACK_RANGE, eye.y - CRYSTAL_ATTACK_RANGE, eye.z - CRYSTAL_ATTACK_RANGE,
            eye.x + CRYSTAL_ATTACK_RANGE, eye.y + CRYSTAL_ATTACK_RANGE, eye.z + CRYSTAL_ATTACK_RANGE);
        List<EndCrystalEntity> crystals = world.getEntitiesByClass(
            EndCrystalEntity.class, box, Entity::isAlive);
        if (crystals.isEmpty()) return false;
        crystals.sort(Comparator.comparingDouble(c -> c.getPos().squaredDistanceTo(eye)));

        BlastOcclusion occlusion = worldOcclusion(world, self);
        BlastTarget selfBody = blastTarget(self, self.getHealth());
        BlastTarget targetBody = blastTarget(target, targetObs.health());
        float selfToughness = (float) self.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
        float selfProtection = EnchantmentHelper.getProtectionAmount(
            world, self, world.getDamageSources().explosion(null, null));
        float targetArmor = 0.0f;
        float targetToughness = 0.0f;
        float targetProtection = 0.0f;
        if (target instanceof LivingEntity living) {
            targetArmor = living.getArmor();
            targetToughness = (float) living.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS);
            targetProtection = EnchantmentHelper.getProtectionAmount(
                world, living, world.getDamageSources().explosion(null, null));
        }

        for (EndCrystalEntity crystal : crystals) {
            Vec3d at = crystal.getPos();
            if (eye.distanceTo(at) > CRYSTAL_ATTACK_RANGE) continue;
            double selfDamage = ExplosionModel.mitigated(
                BlastExposure.damage(selfBody, at.x, at.y, at.z,
                    ExplosionModel.CRYSTAL_POWER, occlusion),
                self.getArmor(), selfToughness, selfProtection);
            double targetDamage = ExplosionModel.mitigated(
                BlastExposure.damage(targetBody, at.x, at.y, at.z,
                    ExplosionModel.CRYSTAL_POWER, occlusion),
                targetArmor, targetToughness, targetProtection);
            CrystalDenialSolver.Decision decision = CrystalDenialSolver.decide(
                selfDamage, targetDamage, self.getHealth(), actionCooldown, ownDetonationAge);
            if (decision.action() != CrystalDenialSolver.Action.DENY) continue;

            RotationMath.Rotation rotation = RotationMath.lookAt(eye, at);
            actuator.snapTo(rotation.yaw(), rotation.pitch());
            if (!actuator.attack(crystal)) return false;
            denials++;
            actionCooldown = ACTION_COOLDOWN;
            return true;
        }
        return false;
    }

    // ── Execution ───────────────────────────────────────────────────────

    private boolean execute(ServerPlayerEntity self,
                            ServerWorld world,
                            InventorySnapshot inventory,
                            PrimeBotActuator actuator,
                            HazardPlan plan) {
        return switch (plan.action()) {
            case PLACE_OBSIDIAN -> placeOnSupport(self, world, inventory, actuator, plan, Items.OBSIDIAN);
            case PLACE_CRYSTAL -> placeCrystal(self, world, inventory, actuator, plan);
            case PLACE_ANCHOR -> {
                boolean placed = placeOnSupport(self, world, inventory, actuator, plan, Items.RESPAWN_ANCHOR);
                if (placed) {
                    pendingAnchor = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
                    pendingAnchorTicks = 0;
                }
                yield placed;
            }
            case PLACE_WEB -> placeOnSupport(self, world, inventory, actuator, plan, Items.COBWEB);
            case CHARGE_ANCHOR -> chargeAnchor(self, world, inventory, actuator, plan);
            case DETONATE_ANCHOR -> detonateAnchor(self, world, inventory, actuator, plan);
            case PLACE_LAVA -> placeLava(self, world, inventory, actuator, plan);
            case DETONATE_CRYSTAL, NONE -> false;
        };
    }

    /**
     * Places a block into the plan's cell by clicking the support underneath.
     *
     * <p>Only a raycast hit on the intended support is accepted, so a wall
     * between the bot and the target turns into a retry instead of a stray
     * block.
     */
    private boolean placeOnSupport(ServerPlayerEntity self,
                                   ServerWorld world,
                                   InventorySnapshot inventory,
                                   PrimeBotActuator actuator,
                                   HazardPlan plan,
                                   Item item) {
        int slot = slotOf(inventory, item);
        if (slot < 0) return false;

        BlockPos cell = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
        BlockPos support = cell.down();
        BlockHitResult hit = aimAt(self, world, actuator, support,
            new Vec3d(cell.getX() + 0.5, cell.getY() - 0.002, cell.getZ() + 0.5));
        if (hit == null || hit.getSide() != Direction.UP) return false;

        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        actuator.interactBlock(Hand.MAIN_HAND, hit);
        placements++;
        return true;
    }

    private boolean placeCrystal(ServerPlayerEntity self,
                                 ServerWorld world,
                                 InventorySnapshot inventory,
                                 PrimeBotActuator actuator,
                                 HazardPlan plan) {
        int slot = slotOf(inventory, Items.END_CRYSTAL);
        if (slot < 0) return false;

        BlockPos base = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
        BlockHitResult hit = aimAt(self, world, actuator, base,
            new Vec3d(base.getX() + 0.5, base.getY() + 1.0 - 0.002, base.getZ() + 0.5));
        if (hit == null) return false;
        if (!isCrystalClear(world, base)) return false;

        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        if (!actuator.interactBlock(Hand.MAIN_HAND, hit)) return false;
        // Use-then-attack is what a client sends in one tick. Queueing both
        // here is what keeps a live opponent from popping the crystal before
        // our own swing lands.
        pendingCrystalPopped = actuator.attackCrystal(base);
        pendingCrystal = base;
        pendingCrystalTicks = 0;
        pendingCrystalAttempts = 0;
        placements++;
        markCrystalQueued();
        return true;
    }

    private boolean chargeAnchor(ServerPlayerEntity self,
                                 ServerWorld world,
                                 InventorySnapshot inventory,
                                 PrimeBotActuator actuator,
                                 HazardPlan plan) {
        int slot = slotOf(inventory, Items.GLOWSTONE);
        if (slot < 0) return false;

        BlockPos anchor = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
        BlockHitResult hit = aimAt(self, world, actuator, anchor,
            new Vec3d(anchor.getX() + 0.5, anchor.getY() + 1.0 - 0.002, anchor.getZ() + 0.5));
        if (hit == null) return false;

        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        actuator.interactBlock(Hand.MAIN_HAND, hit);
        placements++;
        return true;
    }

    /**
     * Detonates a charged anchor in a dimension where it is not usable.
     *
     * <p>The hand must not hold glowstone or the interaction charges instead
     * of firing; any other slot - including empty - falls through to
     * {@code onUse}, which is where the Overworld explosion lives.
     */
    private boolean detonateAnchor(ServerPlayerEntity self,
                                   ServerWorld world,
                                   InventorySnapshot inventory,
                                   PrimeBotActuator actuator,
                                   HazardPlan plan) {
        BlockPos anchor = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
        if (!world.getBlockState(anchor).isOf(Blocks.RESPAWN_ANCHOR)) {
            clearPendingAnchor();
            return false;
        }
        if (RespawnAnchorBlock.isNether(world)) return false;

        int slot = slotWithout(inventory, Items.GLOWSTONE);
        if (slot < 0) return false;

        BlockHitResult hit = aimAt(self, world, actuator, anchor,
            new Vec3d(anchor.getX() + 0.5, anchor.getY() + 1.0 - 0.002, anchor.getZ() + 0.5));
        if (hit == null) return false;

        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        actuator.interactBlock(Hand.MAIN_HAND, hit);
        clearPendingAnchor();
        detonations++;
        return true;
    }

    /**
     * Empties a lava bucket into the target's feet cell.
     *
     * <p>{@code BucketItem} overrides {@code use}, not {@code useOnBlock}, so
     * there is no hit result to hand over: the bucket runs its own raycast
     * along the bot's look vector. The aim travels with the queued use because
     * this pass runs before the weapon controllers, and any of them aiming
     * later in the tick would send the bucket's ray somewhere else.
     */
    private boolean placeLava(ServerPlayerEntity self,
                              ServerWorld world,
                              InventorySnapshot inventory,
                              PrimeBotActuator actuator,
                              HazardPlan plan) {
        int slot = slotOf(inventory, Items.LAVA_BUCKET);
        if (slot < 0) return false;

        BlockPos cell = new BlockPos(plan.baseX(), plan.baseY(), plan.baseZ());
        Vec3d aim = new Vec3d(cell.getX() + 0.5, cell.getY() - 0.002, cell.getZ() + 0.5);
        BlockHitResult hit = aimAt(self, world, actuator, cell.down(), aim);
        if (hit == null) return false;

        RotationMath.Rotation rotation = RotationMath.lookAt(self.getEyePos(), aim);
        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        actuator.useItemAt(Hand.MAIN_HAND, rotation.yaw(), rotation.pitch());
        placements++;
        return true;
    }

    /**
     * Raycasts from the eye to a point inside the clicked block and accepts
     * only a hit on that block. Rotation is snapped through the actuator so
     * this class never writes entity state directly.
     */
    private static BlockHitResult aimAt(ServerPlayerEntity self,
                                        ServerWorld world,
                                        PrimeBotActuator actuator,
                                        BlockPos expected,
                                        Vec3d aim) {
        Vec3d eye = self.getEyePos();
        if (eye.squaredDistanceTo(aim) > PLACE_REACH * PLACE_REACH) return null;

        BlockHitResult hit = world.raycast(new RaycastContext(
            eye, aim,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            self));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        if (!hit.getBlockPos().equals(expected)) return null;

        RotationMath.Rotation rotation = RotationMath.lookAt(eye, aim);
        actuator.snapTo(rotation.yaw(), rotation.pitch());
        return hit;
    }

    // ── Pending crystal ─────────────────────────────────────────────────

    private void tickPendingCrystal(ServerPlayerEntity self,
                                    ServerWorld world,
                                    InventorySnapshot inventory,
                                    WorldState state,
                                    String selfTeam,
                                    DecisionSnapshot decision,
                                    PrimeBotActuator actuator) {
        if (++pendingCrystalTicks > CRYSTAL_TIMEOUT) {
            clearPendingCrystal();
            return;
        }

        EndCrystalEntity crystal = findPendingCrystal(world);
        if (crystal == null) {
            if (pendingCrystalPopped) {
                // The punch drained with the placement. A crystal that is gone
                // now is the blast we queued, not a placement that failed.
                detonations++;
                ownDetonationAge = 0;
                clearPendingCrystal();
                return;
            }
            CrystalRetrySolver.Decision retry = CrystalRetrySolver.decide(
                pendingCrystalAttempts,
                isCrystalClear(world, pendingCrystal),
                withinReach(self.getEyePos(), pendingCrystal),
                actionCooldown);
            switch (retry.action()) {
                case CLEAR -> clearPendingCrystal();
                case WAIT -> { }
                case RETRY -> {
                    GoalType goal = decision.isEmpty() ? GoalType.IDLE : decision.winner();
                    int regen = targetRegenTicks(world, state, selfTeam);
                    if (goal == GoalType.EXPLOSIVE_ASSAULT
                            && DamageWindowSolver.mayPlaceCrystal(regen)) {
                        pendingCrystalAttempts = retry.nextAttempts();
                        retryPlaceCrystal(self, world, inventory, actuator, pendingCrystal);
                    } else if (goal == GoalType.EXPLOSIVE_ASSAULT) {
                        // The retry would land its blast inside the target's
                        // window. Drop the attempt and let the next scan place a
                        // fresh crystal once the window opens.
                        trace.addLast("retry held regen=" + regen);
                        clearPendingCrystal();
                    } else {
                        clearPendingCrystal();
                    }
                }
            }
            return;
        }
        if (pendingCrystalAttempts > 0 && !targetInBlast(world, crystal, state, selfTeam)) {
            clearPendingCrystal();
            return;
        }
        if (self.getEyePos().distanceTo(crystal.getPos()) > CRYSTAL_ATTACK_RANGE) {
            // Out of reach: drop it and let the next scan pick a fresh play.
            // Holding it here used to freeze every hazard action until the
            // 100-tick timeout.
            clearPendingCrystal();
            return;
        }
        // No line-of-sight or attack-charge gate here. Vanilla only checks
        // reach when an entity is attacked, and any hit detonates a crystal.
        // A crystal whose eye sits inside the arena wall is still hittable;
        // canSee compared the eye-to-eye ray and refused every swing on those
        // bases (live: base (6,-60,-1) under the x=6 barrier wall).

        // Face the crystal before the swing. The attack itself bypasses the
        // aim check, so this is what keeps the recorded look and the rotation
        // packet honest about what the bot is hitting.
        RotationMath.Rotation rotation =
            RotationMath.lookAt(self.getEyePos(), crystal.getPos());
        actuator.snapTo(rotation.yaw(), rotation.pitch());

        if (!actuator.attack(crystal)) {
            // A pending hotbar swap drains first; keep the crystal pending and
            // retry next tick rather than counting a detonation that never ran.
            return;
        }
        markCrystalQueued();
        clearPendingCrystal();
        detonations++;
        ownDetonationAge = 0;
    }

    /** Books this tick's window to the crystal and remembers what it is worth. */
    private void markCrystalQueued() {
        crystalQueuedThisTick = true;
        crystalDamageThisTick = Math.max(crystalDamageThisTick, lastPlan.predictedTargetDamage());
    }

    /** The target's vanilla immunity counter, or an open window without one. */
    private static int targetRegenTicks(Entity target) {
        return target instanceof LivingEntity living ? living.timeUntilRegen : 0;
    }

    /** Same counter, resolved from perception when only an observation exists. */
    private static int targetRegenTicks(ServerWorld world, WorldState state, String selfTeam) {
        if (state == null) return 0;
        PlayerObservation observation = GoalContextFactory.selectHostileTarget(state, selfTeam);
        if (observation == null) return 0;
        return targetRegenTicks(world.getEntityById(observation.entityId()));
    }

    private static boolean targetInBlast(ServerWorld world,
                                         EndCrystalEntity crystal,
                                         WorldState state,
                                         String selfTeam) {
        PlayerObservation target = GoalContextFactory.selectHostileTarget(state, selfTeam);
        if (target == null) return false;
        Entity entity = world.getEntityById(target.entityId());
        if (entity == null || entity.isRemoved() || !entity.isAlive()) return false;
        double radius = ExplosionModel.radius(ExplosionModel.CRYSTAL_POWER);
        return entity.getPos().squaredDistanceTo(crystal.getPos()) <= radius * radius;
    }

    private void retryPlaceCrystal(ServerPlayerEntity self,
                                   ServerWorld world,
                                   InventorySnapshot inventory,
                                   PrimeBotActuator actuator,
                                   BlockPos base) {
        int slot = slotOf(inventory, Items.END_CRYSTAL);
        if (slot < 0) {
            clearPendingCrystal();
            return;
        }
        BlockHitResult hit = aimAt(self, world, actuator, base,
            new Vec3d(base.getX() + 0.5, base.getY() + 1.0 - 0.002, base.getZ() + 0.5));
        if (hit == null) {
            clearPendingCrystal();
            return;
        }
        actuator.holdInHand(slot, inventory.selectedHotbarSlot());
        if (!actuator.interactBlock(Hand.MAIN_HAND, hit)) {
            clearPendingCrystal();
            return;
        }
        pendingCrystalPopped = actuator.attackCrystal(base);
        placements++;
        actionCooldown = ACTION_COOLDOWN;
    }

    private EndCrystalEntity findPendingCrystal(ServerWorld world) {
        Box box = new Box(
            pendingCrystal.getX(), pendingCrystal.getY(), pendingCrystal.getZ(),
            pendingCrystal.getX() + 1.0, pendingCrystal.getY() + 2.0, pendingCrystal.getZ() + 1.0);
        List<EndCrystalEntity> crystals =
            world.getEntitiesByClass(EndCrystalEntity.class, box, Entity::isAlive);
        return crystals.isEmpty() ? null : crystals.getFirst();
    }

    private void clearPendingCrystal() {
        pendingCrystal = null;
        pendingCrystalTicks = 0;
        pendingCrystalAttempts = 0;
        pendingCrystalPopped = false;
    }

    private void clearPendingAnchor() {
        pendingAnchor = null;
        pendingAnchorTicks = 0;
    }

    // ── Inventory ───────────────────────────────────────────────────────

    /**
     * Whether the bot carries a way out of a web it has to cross: water breaks
     * the cobweb when placed on it, and a pearl teleports past it. Shears are
     * deliberately absent — this mod has no web-cutting actuation for them.
     */
    private static boolean hasWebEscape(InventorySnapshot inventory) {
        return slotOf(inventory, Items.WATER_BUCKET) >= 0
            || slotOf(inventory, Items.ENDER_PEARL) >= 0;
    }

    private static int slotOf(InventorySnapshot inventory, Item item) {
        String id = Registries.ITEM.getId(item).toString();
        // Hotbar is the sublist at the front, so a quick-barred stack wins and
        // a backpack stack is reported as a main-inventory index; the caller
        // stages it with holdInHand before using it.
        List<ItemDescriptor> main = inventory.mainInventory();
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (descriptor.empty() || descriptor.count() <= 0) continue;
            if (id.equals(descriptor.itemId().toString())) return slot;
        }
        return -1;
    }

    /** First slot that does not hold {@code item}, preferring an empty one. */
    private static int slotWithout(InventorySnapshot inventory, Item item) {
        String id = Registries.ITEM.getId(item).toString();
        List<ItemDescriptor> main = inventory.mainInventory();
        int empty = -1;
        for (int slot = 0; slot < main.size(); slot++) {
            ItemDescriptor descriptor = main.get(slot);
            if (descriptor.empty() || descriptor.count() <= 0) {
                if (empty < 0) empty = slot;
                continue;
            }
            if (!id.equals(descriptor.itemId().toString())) return slot;
        }
        return empty;
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public HazardPlan getLastPlan() {
        return lastPlan;
    }

    public HazardPlan getLastExecutedPlan() {
        return lastExecutedPlan;
    }

    public long getScans() {
        return scans;
    }

    public long getPlacements() {
        return placements;
    }

    public long getDetonations() {
        return detonations;
    }

    public long getDenials() {
        return denials;
    }

    public String getLastTargetName() {
        return lastTargetName;
    }

    public boolean hasPendingCrystal() {
        return pendingCrystal != null;
    }

    /**
     * The anchor this bot placed and has not detonated yet, or {@code null}.
     *
     * <p>Navigation uses it to tell an enemy's anchor from our own combo: the
     * bot stands inside its own blast radius while it charges, and fleeing
     * there would abort the very play the hazard pass is executing.
     */
    public BlockPos getPendingAnchor() {
        return pendingAnchor;
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    /**
     * True when this tick placed or punched a crystal.
     *
     * <p>The hazard pass runs before melee inside the same combat pass, so a
     * sword queued afterwards would close the very window the blast is about to
     * spend: vanilla discards the second instance. The melee pass reads this and
     * stands down instead of racing the crystal for the window.
     */
    public boolean crystalQueuedThisTick() {
        return crystalQueuedThisTick;
    }

    /** Predicted damage on the target for the crystal queued this tick. */
    public double crystalDamageThisTick() {
        return crystalDamageThisTick;
    }

    public String describe() {
        return String.format(Locale.ROOT,
            "HAZARD target=%s last=%s@(%d,%d,%d) pred(self=%.2f target=%.2f) scans=%d place=%d det=%d denials=%d%s",
            lastTargetName.isEmpty() ? "-" : lastTargetName,
            lastPlan.action(), lastPlan.baseX(), lastPlan.baseY(), lastPlan.baseZ(),
            lastPlan.predictedSelfDamage(), lastPlan.predictedTargetDamage(),
            scans, placements, detonations, denials,
            pendingCrystal == null ? "" : " pendingCrystal=(" + pendingCrystal.toShortString() + ")");
    }

    private void recordTrace(HazardPlan plan) {
        trace.addLast(String.format(Locale.ROOT,
            "%s @(%d,%d,%d) self=%.2f target=%.2f%s",
            plan.action(), plan.baseX(), plan.baseY(), plan.baseZ(),
            plan.predictedSelfDamage(), plan.predictedTargetDamage(),
            pendingCrystal == null ? "" : " crystal=" + pendingCrystal.toShortString()));
        while (trace.size() > MAX_TRACE_LINES) {
            trace.removeFirst();
        }
    }

    /** Drops per-life state and counters; call on destroy and respawn. */
    public void reset() {
        scanCooldown = 0;
        actionCooldown = 0;
        ownDetonationAge = CrystalPacingSolver.PLACEMENT_DELAY_TICKS;
        scans = 0;
        placements = 0;
        detonations = 0;
        denials = 0;
        lastTargetName = "";
        lastPlan = HazardPlan.none();
        lastExecutedPlan = HazardPlan.none();
        clearPendingCrystal();
        clearPendingAnchor();
        trace.clear();
    }
}
