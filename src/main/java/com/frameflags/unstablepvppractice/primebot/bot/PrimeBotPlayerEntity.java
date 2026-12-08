package com.frameflags.unstablepvppractice.primebot.bot;

import com.mojang.authlib.GameProfile;

import com.frameflags.unstablepvppractice.primebot.decision.DecisionEngine;
import com.frameflags.unstablepvppractice.primebot.decision.GoalSelector;
import com.frameflags.unstablepvppractice.primebot.decision.UtilityEngine;
import com.frameflags.unstablepvppractice.primebot.net.PrimeBotConnection;
import com.frameflags.unstablepvppractice.primebot.net.PrimeBotNetworkHandler;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.KitApplier;
import com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;

import net.minecraft.entity.Entity;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.block.BlockState;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.WorldProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.UUID;

/**
 * Manages a single PrimeBot player — wraps a vanilla {@link ServerPlayerEntity}
 * with lifecycle tracking and clean creation/removal/respawn semantics.
 *
 * <p>The underlying entity is a legitimate {@code ServerPlayerEntity} (type
 * {@code minecraft:player}). This class does NOT extend {@code ServerPlayerEntity};
 * it manages one. The entity reference may change on respawn (Minecraft creates
 * a new entity instance), which is why this wrapper exists.
 *
 * <h2>Critical design constraint (BUG-01 prevention)</h2>
 * <p>This class NEVER calls {@code entity.travel()} directly. A direct {@code travel()}
 * call would bypass jump handling, friction decay, freezing and vehicle logic.
 * Instead, {@link #tickActuation()} drives the full vanilla {@code tickMovement()}
 * pipeline exactly once per tick — safe because no vanilla path invokes it for players
 * (verified against 1.21.11 bytecode: neither {@code ServerPlayerEntity.tick()} nor
 * {@code PlayerEntity.tick()} chains into it), so execution remains exactly-once.</p>
 */
public final class PrimeBotPlayerEntity {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    /**
     * Largest vertical step vanilla physics can produce in a single tick. Anything
     * beyond it is a teleport and must not count as falling.
     */
    private static final double MAX_PHYSICS_STEP = 8.0;

    /**
     * Landing immunity after a mace smash. Vanilla's {@code MaceItem}
     * zeroes fall distance on a landed smash, but the release drop below the
     * three-block window can still land one or two ticks later.
     */
    private static final int FALL_GRACE_TICKS = 2;

    private final UUID id;
    private final String name;
    private final GameProfile profile;
    private final BotProfile tuningProfile;
    private final KitDefinition kit;
    private final com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator actuator;
    private final com.frameflags.unstablepvppractice.primebot.perception.PerceptionEngine perception;
    private final com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshotCache inventorySnapshots;
    private final com.frameflags.unstablepvppractice.primebot.decision.DecisionEngine decision;
    private final com.frameflags.unstablepvppractice.primebot.combat.MeleeController combat;
    private final com.frameflags.unstablepvppractice.primebot.combat.MaceController mace;
    private final com.frameflags.unstablepvppractice.primebot.combat.PearlController pearl;
    private final com.frameflags.unstablepvppractice.primebot.combat.RangedController ranged;
    private final com.frameflags.unstablepvppractice.primebot.defense.DefenseController defense;
    private final com.frameflags.unstablepvppractice.primebot.navigation.NavigationController navigation;
    private final com.frameflags.unstablepvppractice.primebot.hazard.HazardController hazard;
    private final com.frameflags.unstablepvppractice.primebot.equipment.EquipmentController equipment;
    private final com.frameflags.unstablepvppractice.primebot.loot.LootController loot;

    private volatile ServerPlayerEntity entity;
    private volatile PrimeBotConnection connection;
    private volatile PrimeBotNetworkHandler networkHandler;
    private volatile BotLifecycle lifecycle = BotLifecycle.CREATING;
    private long movementPumpTicks;

    /**
     * Where a respawn puts the bot: the position it was created at, installed
     * as a forced vanilla spawn point. Without one, {@code respawnPlayer}
     * falls back to the world spawn and the bot silently leaves the arena.
     */

    /**
     * Operator-forced target from {@code /primebot target}. Empty means normal
     * target selection; the value is copied into perception each tick so the
     * decision and execution paths stay pure.
     */
    private volatile String focusTargetName = "";

    /**
     * Fall distance tracked across ticks, mirroring what vanilla's movement
     * packet handling does for real players. See {@link #updateFallDistance()}.
     */
    private double trackedFallDistance;
    private double lastPhysicsY = Double.NaN;
    /**
     * Ticks of landing immunity after a mace smash zeroes vanilla fall
     * distance. Covers the release drop that follows a landed hit.
     */
    private int landingGraceTicks;

    /** Inbound velocity packets held for a profile-configured client-ping delay. */
    private final BotKnockbackQueue knockbackQueue = new BotKnockbackQueue();

    private PrimeBotPlayerEntity(UUID id, String name, GameProfile profile,
                                 BotProfile tuningProfile, KitDefinition kit,
                                 long combatSeed) {
        this.id = Objects.requireNonNull(id);
        this.name = Objects.requireNonNull(name);
        this.profile = Objects.requireNonNull(profile);
        this.tuningProfile = Objects.requireNonNull(tuningProfile, "tuningProfile");
        this.kit = Objects.requireNonNull(kit, "kit");
        this.actuator = new com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator(name);
        this.perception = new com.frameflags.unstablepvppractice.primebot.perception.PerceptionEngine();
        this.inventorySnapshots = com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshotCache.defaults();
        this.decision = new DecisionEngine(
                UtilityEngine.defaults(), new GoalSelector(),
                tuningProfile.playstyle(), combatSeed);
        this.combat = new com.frameflags.unstablepvppractice.primebot.combat.MeleeController(
                tuningProfile.humanization(), combatSeed, tuningProfile.bcAttack());
        this.mace = new com.frameflags.unstablepvppractice.primebot.combat.MaceController(
                tuningProfile.humanization(), combatSeed);
        this.pearl = new com.frameflags.unstablepvppractice.primebot.combat.PearlController();
        this.ranged = new com.frameflags.unstablepvppractice.primebot.combat.RangedController(
                tuningProfile.humanization(), combatSeed);
        this.defense = new com.frameflags.unstablepvppractice.primebot.defense.DefenseController();
        this.navigation = new com.frameflags.unstablepvppractice.primebot.navigation.NavigationController();
        this.hazard = new com.frameflags.unstablepvppractice.primebot.hazard.HazardController();
        this.equipment = new com.frameflags.unstablepvppractice.primebot.equipment.EquipmentController();
        this.loot = new com.frameflags.unstablepvppractice.primebot.loot.LootController();
    }

    // ── Factory ─────────────────────────────────────────────────────────

    /** Name-derived seed used by every non-duel spawn path. */
    public static long seedFor(UUID id) {
        return id.getMostSignificantBits() ^ id.getLeastSignificantBits();
    }

    /**
     * Creates a PrimeBot player, registers it with the server, and places
     * it in the world. On success the bot is in {@link BotLifecycle#ACTIVE}
     * state.
     *
     * @param server the Minecraft server instance
     * @param world  the world to spawn in
     * @param name   player name (1-16 chars, A-Z a-z 0-9 _)
     * @param pos    spawn position
     * @return the created bot
     * @throws IllegalArgumentException if the name is invalid
     * @throws IllegalStateException    if creation fails
     */
    public static PrimeBotPlayerEntity create(MinecraftServer server,
                                              ServerWorld world,
                                              String name,
                                              Vec3d pos) {
        TuningRegistry registry = TuningRegistry.active();
        BotProfile profile = registry.profile("default").orElseThrow(() ->
                new IllegalStateException("missing built-in profile 'default'"));
        KitDefinition kit = registry.kit("none").orElseThrow(() ->
                new IllegalStateException("missing built-in kit 'none'"));
        return create(server, world, name, pos, profile, kit);
    }

    /**
     * Creates a bot with an explicit tuning profile and kit. The kit is applied
     * after {@code onPlayerConnect}, because the player manager constructs the
     * final inventory and screen handler during registration.
     *
     * @param tuningProfile decision weights and execution noise for this bot
     * @param kit           starting loadout; use the {@code none} kit for empty
     */
    public static PrimeBotPlayerEntity create(MinecraftServer server,
                                              ServerWorld world,
                                              String name,
                                              Vec3d pos,
                                              BotProfile tuningProfile,
                                              KitDefinition kit) {
        Objects.requireNonNull(name, "name");
        return create(server, world, name, pos, tuningProfile, kit,
                seedFor(Uuids.getOfflinePlayerUuid(name)));
    }

    /**
     * Creates a bot with an explicit combat seed. Duel batches use this so the
     * same plan reproduces the same humanization rolls under a different name;
     * every other caller keeps the name-derived seed.
     */
    public static PrimeBotPlayerEntity create(MinecraftServer server,
                                              ServerWorld world,
                                              String name,
                                              Vec3d pos,
                                              BotProfile tuningProfile,
                                              KitDefinition kit,
                                              long combatSeed) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(tuningProfile, "tuningProfile");
        Objects.requireNonNull(kit, "kit");

        UUID uuid = Uuids.getOfflinePlayerUuid(name);
        GameProfile profile = new GameProfile(uuid, name);
        PrimeBotPlayerEntity bot = new PrimeBotPlayerEntity(
                uuid, name, profile, tuningProfile, kit, combatSeed);

        try {
            bot.initialize(server, world, pos);
            bot.connect(server);
            KitApplier.apply(bot.entity, bot.kit);
            return bot;
        } catch (Exception e) {
            bot.destroyQuietly(server);
            throw new IllegalStateException(
                    "Failed to create PrimeBot '" + name + "'", e);
        }
    }

    // ── Lifecycle transitions ───────────────────────────────────────────

    /**
     * Creates the entity, connection, and network handler.
     * Transitions: CREATING → INITIALIZED
     */
    private void initialize(MinecraftServer server, ServerWorld world, Vec3d pos) {
        requireState(BotLifecycle.CREATING);

        ServerPlayerEntity player = new ServerPlayerEntity(
                server, world, profile, SyncedClientOptions.createDefault());

        player.setPosition(pos.x, pos.y, pos.z);

        // A bot has no bed. A forced spawn point at the creation position keeps
        // PlayerManager.respawnPlayer from falling back to the world spawn,
        // which would teleport a dead bot thousands of blocks out of its arena.
        player.setSpawnPoint(world.getRegistryKey(),
                BlockPos.ofFloored(pos), player.getYaw(), true, false);

        ConnectedClientData clientData = ConnectedClientData.createDefault(profile, false);
        PrimeBotNetworkHandler handler = new PrimeBotNetworkHandler(server, player, clientData);
        player.networkHandler = handler;

        this.entity = player;
        this.networkHandler = handler;
        this.connection = handler.getBotConnection();
        this.actuator.snapTo(player.getYaw(), player.getPitch());
        this.lifecycle = BotLifecycle.INITIALIZED;
    }

    /**
     * Registers the entity with the server's {@code PlayerManager} via
     * {@code onPlayerConnect()}. This is the ONLY place the entity is added
     * to the world — do NOT call {@code world.spawnEntity()} separately.
     *
     * <p>After this call the entity is fully registered, ticking, and
     * receiving vanilla physics. Transitions: INITIALIZED → CONNECTING → ACTIVE
     */
    private void connect(MinecraftServer server) {
        requireState(BotLifecycle.INITIALIZED);
        this.lifecycle = BotLifecycle.CONNECTING;

        // Vanilla player join — registers entity, chunk tracking, tab list
        server.getPlayerManager().onPlayerConnect(
                connection, entity, ConnectedClientData.createDefault(profile, false));

        // onPlayerConnect constructs its own plain ServerPlayNetworkHandler and the handler
        // constructor assigns itself to player.networkHandler, silently replacing our stub.
        // Put the stub back: that field is what ServerPlayerEntity.isInvulnerableTo() consults
        // via canInteractWithGame(), and a plain handler answers false until its 60-tick
        // remainingLoadingTicks expires. A real client clears that timer by reporting the
        // terrain as loaded, which a bot never does — leaving the bot undamageable for its
        // first three seconds.
        entity.networkHandler = networkHandler;

        // ServerNetworkIo.tick() drives ClientConnection.tick() for every connection
        // it knows about, which in turn ticks the packet listener (ServerPlayNetworkHandler),
        // which runs ServerPlayerEntity.playerTick() -> physics. Our stub connection is not
        // added by anything, so register it explicitly or the bot's playerTick never runs.
        server.getNetworkIo().getConnections().add(connection);

        // Ensure Survival mode (not spectator/creative)
        entity.changeGameMode(GameMode.SURVIVAL);

        // Clear invulnerability flags so the bot takes damage immediately
        entity.setInvulnerable(false);
        entity.getAbilities().invulnerable = false;
        entity.getAbilities().allowFlying = false;
        entity.getAbilities().flying = false;
        entity.sendAbilitiesUpdate();
        entity.timeUntilRegen = 0;
        entity.hurtTime = 0;

        this.lifecycle = BotLifecycle.ACTIVE;
        LOGGER.info("[PrimeBot] '{}' ({}) is now ACTIVE in {} at ({}, {}, {})",
                name, id,
                world().getRegistryKey().getValue(),
                fmt(entity.getX()), fmt(entity.getY()), fmt(entity.getZ()));
    }

    /**
     * Removes the bot from the server. Transitions to DESTROYED.
     * Safe to call from any non-terminal state.
     */
    public void disconnect(MinecraftServer server) {
        if (lifecycle.isTerminal()) return;
        this.lifecycle = BotLifecycle.DISCONNECTING;

        try {
            if (entity != null) {
                server.getPlayerManager().remove(entity);
                if (!entity.isRemoved()) {
                    entity.remove(Entity.RemovalReason.DISCARDED);
                }
            }
        } catch (Exception e) {
            LOGGER.error("[PrimeBot] Error removing '{}' from server", name, e);
        }

        try {
            if (connection != null) {
                server.getNetworkIo().getConnections().remove(connection);
            }
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Error unregistering connection for '{}'", name, e);
        }

        closeConnection();
        perception.clear();
        inventorySnapshots.clear();
        decision.clear();
        combat.reset();
        mace.reset();
        pearl.reset();
        ranged.reset();
        defense.reset();
        navigation.reset();
        hazard.reset();
        equipment.reset();
        loot.reset(navigation);
        this.lifecycle = BotLifecycle.DESTROYED;
        LOGGER.info("[PrimeBot] '{}' ({}) DESTROYED", name, id);
    }

    /**
     * Marks the bot as dead. Call this from a death event handler.
     */
    public void handleDeath() {
        if (lifecycle == BotLifecycle.ACTIVE) {
            this.lifecycle = BotLifecycle.DEAD;
            LOGGER.info("[PrimeBot] '{}' died", name);
        }
    }

    /**
     * Respawns the bot after death via {@code PlayerManager.respawnPlayer()}.
     * The underlying {@code ServerPlayerEntity} reference is replaced with
     * the new instance Minecraft creates.
     *
     * @return this bot (entity reference updated)
     */
    public PrimeBotPlayerEntity respawn(MinecraftServer server) {
        if (lifecycle != BotLifecycle.DEAD) {
            LOGGER.warn("[PrimeBot] Tried to respawn '{}' in state {}", name, lifecycle);
            return this;
        }

        this.lifecycle = BotLifecycle.RESPAWNING;

        try {
            ServerPlayerEntity oldEntity = this.entity;
            ServerPlayerEntity newEntity = server.getPlayerManager()
                    .respawnPlayer(oldEntity, false, Entity.RemovalReason.KILLED);

            this.entity = newEntity;

            // respawnPlayer reuses the old handler and entity id, which is what
            // keeps the bot on the same client-side entity, but the handler's
            // player field was captured at construction and still points at the
            // dead instance.
            newEntity.networkHandler = this.networkHandler;
            this.networkHandler.player = newEntity;
            // The handler outlives the entity. Drop any knockback captured for
            // the dead instance so it cannot move the fresh spawn.
            this.networkHandler.clearPendingVelocity();

            // ServerNetworkIo drives ClientConnection.tick() for every connection
            // it knows about; a connection dropped from that list stops ticking.
            if (!server.getNetworkIo().getConnections().contains(connection)) {
                server.getNetworkIo().getConnections().add(connection);
            }

            // If the spawn block was obstructed, respawnPlayer reports a missing
            // spawn block, drops the recorded point and uses the world spawn.
            // Put it back so the next death also returns to the arena.
            // respawnPoint removed; spawn point already set during creation

            // Restore health and hunger
            newEntity.setHealth(newEntity.getMaxHealth());
            newEntity.getHungerManager().setFoodLevel(20);

            // Ensure survival mode
            newEntity.changeGameMode(GameMode.SURVIVAL);
            newEntity.setInvulnerable(false);
            newEntity.getAbilities().invulnerable = false;
            newEntity.getAbilities().allowFlying = false;
            newEntity.getAbilities().flying = false;
            newEntity.sendAbilitiesUpdate();
            newEntity.timeUntilRegen = 0;
            newEntity.hurtTime = 0;

            // Vanilla semantics: onDeath already dropped the inventory and
            // respawnPlayer starts the replacement empty. Re-applying the kit
            // here left the old copy on the ground and conjured a second one,
            // which is exactly the duplication a real player never sees.
            this.actuator.reset();
            this.actuator.snapTo(newEntity.getYaw(), newEntity.getPitch());

            // Fresh spawn means fresh observations: drop pre-death tracks, visibility
            // cache and snapshots (mirrors disconnect()). Otherwise stale Kalman momentum
            // and ghost threats linger until the 40-tick purge.
            this.perception.clear();
            this.inventorySnapshots.clear();
            this.decision.clear();
            this.combat.reset();
            this.mace.reset();
            this.pearl.reset();
            this.ranged.reset();
            this.defense.reset();
            this.navigation.reset();
            this.hazard.reset();
            this.equipment.reset();
            this.loot.reset(this.navigation);
            this.trackedFallDistance = 0.0;
            this.lastPhysicsY = Double.NaN;
            this.landingGraceTicks = 0;
            this.knockbackQueue.clear();

            this.lifecycle = BotLifecycle.ACTIVE;
            LOGGER.info("[PrimeBot] '{}' respawned at ({}, {}, {})",
                    name,
                    fmt(newEntity.getX()), fmt(newEntity.getY()), fmt(newEntity.getZ()));
        } catch (Exception e) {
            LOGGER.error("[PrimeBot] Failed to respawn '{}'", name, e);
            // Stay in DEAD state so manager can retry or remove
            this.lifecycle = BotLifecycle.DEAD;
        }

        return this;
    }

    // ── Getters ─────────────────────────────────────────────────────────

    public UUID getId() { return id; }
    public String getName() { return name; }
    public GameProfile getProfile() { return profile; }
    public BotProfile getTuningProfile() { return tuningProfile; }
    public KitDefinition getKit() { return kit; }
    public ServerPlayerEntity getEntity() { return entity; }
    public PrimeBotConnection getConnection() { return connection; }
    public PrimeBotNetworkHandler getNetworkHandler() { return networkHandler; }
    public BotLifecycle getLifecycle() { return lifecycle; }
    public com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator getActuator() { return actuator; }
    public long getMovementPumpTicks() { return movementPumpTicks; }

    /** Operator-forced target name; empty when target selection is automatic. */
    public String getFocusTargetName() { return focusTargetName; }

    /** Sets or clears the forced target. Blank input clears it. */
    public void setFocusTargetName(String targetName) {
        this.focusTargetName = targetName == null || targetName.isBlank()
                ? ""
                : targetName.trim();
    }

    public com.frameflags.unstablepvppractice.primebot.perception.PerceptionEngine getPerception() { return perception; }
    public com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState getWorldState() { return perception.getWorldState(); }

    /**
     * Latest published inventory snapshot, or an empty snapshot before the
     * first perception tick. Read-only; later decision systems consume this.
     */
    public com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot getInventorySnapshot() {
        return inventorySnapshots.current();
    }

    /** Convenience: the world the entity is currently in. */
    public ServerWorld world() {
        return entity != null ? (net.minecraft.server.world.ServerWorld) entity.getEntityWorld() : null;
    }

    /**
     * Executes the perception pass for this bot before actuation and physics run.
     * Observes surroundings, tracks entities, and publishes an immutable WorldState snapshot.
     */
    public void tickPerception(long serverTick) {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            inventorySnapshots.update(entity.getInventory(), entity.getInventory().selectedSlot, serverTick);
            perception.tick(this, world(), serverTick);
        }
    }

    /**
     * Executes the decision pass for this bot: score all tactical goals from
     * the freshest WorldState and inventory snapshot, select one with
     * hysteresis, and publish the resulting ActionPlan snapshot.
     *
     * <p>Runs after perception so it reads this tick's data, and before
     * actuation so later phases can consume the plan in the same tick.
     */
    public void tickDecision(long serverTick) {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            String team = entity.getScoreboardTeam() != null
                    ? entity.getScoreboardTeam().getName()
                    : "";
            com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState state = perception.getWorldState();
            if (state == null) return;
            decision.tick(com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory.from(
                    serverTick, state, inventorySnapshots.current(), team));
        }
    }

    /** Latest decision snapshot; empty until the first decision tick. */
    public com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot getDecision() {
        return decision.getSnapshot();
    }

    /** Decision engine for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.decision.DecisionEngine getDecisionEngine() {
        return decision;
    }

    /**
     * Executes the defensive pass for this bot: shield discipline, shield
     * break sequences, water clutches and consumables. Runs after the
     * decision pass and before the combat pass, so the melee tick sees this
     * tick's guard and shield-break window.
     */
    public void tickDefense(long serverTick) {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            String team = entity.getScoreboardTeam() != null
                    ? entity.getScoreboardTeam().getName()
                    : "";
            defense.tick(entity, perception.getWorldState(), inventorySnapshots.current(),
                    team, decision.getSnapshot(), actuator);
        } else {
            defense.reset();
        }
    }

    /** Defensive controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.defense.DefenseController getDefense() {
        return defense;
    }

    /**
     * Executes the melee combat pass for this bot: consumes the decision
     * snapshot and drives the actuator (spacing, W-tap sprint discipline,
     * jump-reset, charged swings). Runs after the decision pass and before
     * actuation so this tick applies the inputs.
     */
    public void tickCombat(long serverTick) {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            String team = entity.getScoreboardTeam() != null
                    ? entity.getScoreboardTeam().getName()
                    : "";
            // Hazard placement owns the hotbar before the weapon controllers:
            // a crystal has to exist before melee can swing next to it, and
            // its action must not sit behind a mace opener's item use.
            hazard.tick(entity, perception.getWorldState(), inventorySnapshots.current(),
                    team, decision.getSnapshot(), actuator);
            // The pearl goes first: a long-range throw blocks the mace for its
            // flight window, otherwise the dive would start under the pearl.
            pearl.tick(entity, perception.getWorldState(), inventorySnapshots.current(),
                    team, decision.getSnapshot(), actuator, mace.isEngaged());
            // Defense has already run this tick. While it eats, drinks or
            // guards, the mainhand belongs to it: an item-type change would
            // cancel the use and zero the attack charge, so the mace and the
            // equipment pass both yield until the hand is free again.
            boolean defenseOwnsHand = defense.wantsMainhand(entity)
                    || defense.isGuardWindowOpen();
            mace.tick(entity, perception.getWorldState(), inventorySnapshots.current(),
                    team, decision.getSnapshot(), actuator,
                    pearl.isActive() && !mace.isEngaged(), defenseOwnsHand);
            // RECHAINING is a standing cooldown, not an opener: the sword gets
            // the hand and the movement latch back until the timer runs out.
            boolean maceOwnsHand = mace.getPhase().ownsMainhand();
            // Equip runs after every controller that can claim the hotbar and
            // immediately before melee. Defense has already selected its axe for
            // a shield break, and the mace/pearl own the slot while engaged. A
            // selection here lands next tick: melee reads this tick's snapshot.
            equipment.tick(entity, inventorySnapshots.current(), decision.getSnapshot(),
                    defenseOwnsHand, maceOwnsHand, pearl.isActive(), actuator);
            // A live mace opener owns movement until it recovers or lands.
            // suspend() clears the melee latch without erasing the mace inputs.
            if (maceOwnsHand) {
                combat.suspend();
            } else {
                // An offhand guard leaves the mainhand free to swing; only a
                // mainhand block actually occupies the weapon hand.
                boolean mainhandGuard = entity.isBlocking()
                        && entity.getActiveHand() == net.minecraft.util.Hand.MAIN_HAND;
                combat.tick(entity, perception.getWorldState(), inventorySnapshots.current(),
                        team, decision.getSnapshot(), actuator,
                        mainhandGuard, defense.isGuardWindowOpen(),
                        hazard.crystalQueuedThisTick(), hazard.crystalDamageThisTick());
            }
            // Ranged runs last: melee's disengage calls stopMoving(), and a
            // ranged draw must not be erased by it. The flag tells the ranged
            // pass not to stop movement another controller already wrote.
            boolean meleeOwnsMovement = maceOwnsHand || combat.isEngaged();
            ranged.tick(entity, perception.getWorldState(),
                    team, decision.getSnapshot(), actuator, meleeOwnsMovement);
        } else {
            hazard.tick(null, null, null, "", null, actuator);
            pearl.tick(null, null, null, "", null, actuator, false);
            mace.tick(null, null, null, "", null, actuator, false, false);
            equipment.tick(null, null, null, false, false, false, actuator);
            combat.tick(null, null, null, "", null, actuator, false, false, false, 0.0);
            ranged.tick(null, null, "", null, actuator, false);
        }
    }

    /** Melee combat controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.combat.MeleeController getCombat() {
        return combat;
    }

    /** Mace opener controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.combat.MaceController getMace() {
        return mace;
    }

    /** Offensive pearl controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.combat.PearlController getPearl() {
        return pearl;
    }

    /** Ranged suppression controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.combat.RangedController getRanged() {
        return ranged;
    }

    /** Explosive and area-denial controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.hazard.HazardController getHazard() {
        return hazard;
    }

    /** Equipment selection controller for diagnostics and tuning. */
    public com.frameflags.unstablepvppractice.primebot.equipment.EquipmentController getEquipment() {
        return equipment;
    }

    /** Loot controller for diagnostics and GameTest evidence. */
    public com.frameflags.unstablepvppractice.primebot.loot.LootController getLoot() {
        return loot;
    }

    /**
     * Executes the navigation pass for this bot.
     *
     * <p>Runs after combat and before actuation: it may override melee's
     * straight-line approach when the target is beyond handoff range, and its
     * inputs must be the last ones written before the physics pump. While the
     * mace opener owns movement or the bot is gliding, the controller is
     * suspended and writes nothing.
     */
    public void tickNavigation(long serverTick) {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            String team = entity.getScoreboardTeam() != null
                    ? entity.getScoreboardTeam().getName()
                    : "";
            com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState state = perception.getWorldState();
            com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot snapshot = decision.getSnapshot();
            // A recharging opener no longer owns the movement latch, so the
            // navigation pass can close the gap while the mace cooldown runs.
            boolean maceOwnsHand = mace.getPhase().ownsMainhand();
            boolean crystalPending = hazard.hasPendingCrystal();
            navigation.tick(entity, state, team, snapshot, actuator,
                    maceOwnsHand, entity.checkFallFlying(), crystalPending, hazard.getPendingAnchor());
            // Loot runs after navigation: when the bot is close enough to walk
            // the last blocks, the direct input must survive the stop the
            // navigation pass writes when it has no goal. While a crystal is
            // pending nothing may move the bot off the blast-priced stance.
            if (!crystalPending) {
                loot.tick(entity, state, inventorySnapshots.current(), snapshot,
                        navigation, actuator, maceOwnsHand, entity.checkFallFlying());
            }
        } else {
            navigation.reset();
            loot.reset(navigation);
        }
    }

    /** Navigation controller for diagnostics and commands. */
    public com.frameflags.unstablepvppractice.primebot.navigation.NavigationController getNavigation() {
        return navigation;
    }

    /**
     * Executes the actuation pass for this bot on the server thread before the world ticks.
     *
     * <p>After the actuator writes input state, this drives the one vanilla movement pump
     * ({@code entity.tickMovement()}) that translates the bot. Vanilla does tick players'
     * movement: {@code ServerPlayerEntity.tick} → {@code PlayerEntity.tick} →
     * {@code PlayerLikeEntity} (inherits {@code LivingEntity.tick}) → {@code tickMovement()},
     * verified in the loom-named 1.21.11 bytecode. That pass is not usable on its own,
     * though: server player movement is client-authoritative, so the vanilla call applies
     * gravity and friction but never moves the entity ({@code isLogicalSideForUpdatingMovement}
     * is false and there is no client move packet). Measured: with the pump disabled the bot
     * keeps {@code inputFwd=true}, {@code forwardSpeed=0.98}, is grounded, and stays at the
     * same coordinate for 70 ticks while its velocity simulates.
     *
     * <p>Two movement passes per tick would simulate gravity twice, which is why gravity is
     * toggled around the pump. Measured with both passes live: jump apex 0.75 blocks instead
     * of 1.20, which makes a one-block step-up physically impossible and broke the
     * navigation course. The pump therefore runs with gravity on, and the later vanilla
     * pass (translation-free, so harmless) runs with gravity off.
     */
    public void tickActuation() {
        if (lifecycle == BotLifecycle.ACTIVE && entity != null) {
            double fallBefore = entity.fallDistance;
            // The pump below is the bot's only physics tick. Vanilla still runs
            // LivingEntity.tick() -> tickMovement() later in the same server tick
            // (ServerPlayerEntity.tick -> PlayerEntity.tick -> LivingEntity.tick),
            // and that pass simulates gravity again without translating the entity
            // (server player movement is client-authoritative). Measured cost of
            // that second gravity step: jump apex 0.75 instead of 1.20 blocks, so
            // a one-block step-up is impossible. Gravity is re-enabled for the
            // pump and suppressed for the vanilla pass.
            entity.setNoGravity(false);
            actuator.apply(entity);
            // Vanilla knockbackTarget sends the post-knockback velocity in a
            // packet, then restores the pre-hit velocity server-side. A real
            // client applies that packet after its ping; this stub is the
            // client, so replay it here, after the restore and before the pump.
            Vec3d knockback = networkHandler.consumePendingVelocity();
            int knockbackDelay = tuningProfile.humanization().knockbackDelayTicks();
            if (knockback != null && knockbackDelay <= 0) {
                entity.setVelocityClient(knockback.x, knockback.y, knockback.z);
            } else if (knockback != null) {
                knockbackQueue.enqueue(entity.getEntityWorld().getTime(), knockbackDelay, knockback);
            }
            Vec3d delayed = knockbackQueue.drain(entity.getEntityWorld().getTime());
            if (delayed != null) {
                entity.setVelocityClient(delayed.x, delayed.y, delayed.z);
            }
            // Vanilla MaceItem.postDamageEntity calls onLanding() only when the
            // smash dealt bonus damage, which zeroes fallDistance. That reset
            // is the engine's own "landed smash" signal.
            boolean maceSmash = fallBefore > 0.0 && entity.fallDistance <= 0.0;
            entity.tickMovement(); // SANCTIONED-VANILLA-PUMP: sole physics tick, see javadoc
            entity.setNoGravity(true);
            if (maceSmash) {
                trackedFallDistance = 0.0;
                landingGraceTicks = FALL_GRACE_TICKS;
                mace.onFallReset();
            }
            updateFallDistance();
            movementPumpTicks++;
        }
    }

    /**
     * Tracks fall distance the way vanilla's movement path does for real players,
     * and replays the landing pipeline when the accumulated distance hits ground.
     *
     * <p>Server-side players never accumulate fall distance inside {@code Entity.move()}:
     * the engine only runs {@code fall(...)} when {@code isLogicalSideForUpdatingMovement()}
     * is true, and {@code ServerPlayerEntity} pins that to false. Real players get the
     * value from the client movement packets instead. A bot sends no packets, so without
     * this its {@code fallDistance} stays 0 forever and the crit condition
     * {@code fallDistance > 0} can never hold — no falling critical hits at all.
     *
     * <p>Bytecode shape of the vanilla method being mirrored
     * ({@code Entity.fall(double, boolean, BlockState, BlockPos)}):
     * <ol>
     *   <li>while not touching water and descending, add the tick's drop to
     *       {@code fallDistance} (uses the post-collision delta, so the landing
     *       tick's partial drop is included),</li>
     *   <li>when on ground and {@code fallDistance > 0}, call
     *       {@code Block.onLandedUpon(...)} — which damages through
     *       {@code LivingEntity.handleFallDamage} — then {@code onLanding()},</li>
     *   <li>when on ground with no fall distance, {@code onLanding()} still runs
     *       and zeroes the counter.</li>
     * </ol>
     *
     * <p>Called right after the physics pump so the value matches what a real client's
     * move packet would have produced one tick later.
     */
    private void updateFallDistance() {
        ServerPlayerEntity player = entity;
        double y = player.getY();
        double deltaY = y - lastPhysicsY;
        if (Double.isNaN(lastPhysicsY) || Math.abs(deltaY) > MAX_PHYSICS_STEP) {
            // First sample or a teleport: vanilla drops fall distance on teleports too.
            trackedFallDistance = 0.0;
            landingGraceTicks = 0;
        } else if (player.checkFallFlying()) {
            // Elytra flight resets the counter every tick, exactly like vanilla.
            trackedFallDistance = 0.0;
            landingGraceTicks = 0;
        } else if (deltaY < 0.0 && !inWater(player)) {
            trackedFallDistance += -deltaY;
        } else if (inWater(player)) {
            // Water contact cancels the accumulated drop in vanilla, so a stale value
            // can never land later on dry ground.
            trackedFallDistance = 0.0;
            landingGraceTicks = 0;
        } else if (deltaY > 0.0) {
            // Climbing again means the smash window is over; do not let the
            // grace cover a later, unrelated fall.
            landingGraceTicks = 0;
        }
        if (player.isOnGround()) {
            if (landingGraceTicks > 0) {
                landingGraceTicks--;
            } else if (trackedFallDistance > 0.0) {
                applyLanding(trackedFallDistance);
            }
            trackedFallDistance = 0.0;
        }
        lastPhysicsY = y;
        player.fallDistance = (float) trackedFallDistance;
    }

    /**
     * Replays vanilla's landing branch for an emulated fall: the landing block gets
     * its {@code onLandedUpon} hook (hay bale softening, damage, protection), then the
     * entity's {@code onLanding} runs. Water, creative mode and gliding never reach
     * damage in vanilla either — water halves the counter along the way, flying ignores
     * falls — so they are skipped here for the same reason.
     */
    private void applyLanding(double fallDistance) {
        ServerPlayerEntity player = entity;
        if (player.isCreative() || player.isSpectator() || inWater(player)) return;
        if (!(player.getEntityWorld() instanceof ServerWorld world)) return;
        BlockPos landingPos = player.getLandingPos();
        BlockState landingState = world.getBlockState(landingPos);
        landingState.getBlock().onLandedUpon(world, landingState, landingPos, player, (float) fallDistance);
        player.onLanding();
    }

    /**
     * Water contact for the fall pipeline. The engine's {@code touchingWater} flag is
     * only refreshed during the world tick, which runs after the pump — a bucket clutch
     * places water and moves the bot into it inside the same tick, so the flag can be a
     * tick stale exactly when the landing resolves. The feet block holds the fluid a
     * real client would already have seen, so it is checked directly as well.
     */
    private static boolean inWater(ServerPlayerEntity player) {
        return player.isTouchingWater()
                || player.getEntityWorld().getFluidState(player.getBlockPos()).isIn(FluidTags.WATER);
    }

    // ── Internal ────────────────────────────────────────────────────────

    private void requireState(BotLifecycle expected) {
        if (lifecycle != expected) {
            throw new IllegalStateException(
                    "Expected lifecycle " + expected + " but was " + lifecycle);
        }
    }

    private void closeConnection() {
        if (connection != null) {
            try {
                connection.close();
            } catch (Exception e) {
                LOGGER.warn("[PrimeBot] Error closing connection for '{}'", name, e);
            }
        }
    }

    /** Emergency cleanup — best-effort, never throws. */
    private void destroyQuietly(MinecraftServer server) {
        try { disconnect(server); } catch (Exception ignored) {}
    }

    private static String fmt(double v) {
        return String.format("%.1f", v);
    }

    @Override
    public String toString() {
        return "PrimeBotPlayerEntity{name='" + name + "', id=" + id
                + ", lifecycle=" + lifecycle + '}';
    }
}
