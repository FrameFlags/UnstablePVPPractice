package com.frameflags.unstablepvppractice.primebot.recording;

import com.frameflags.unstablepvppractice.primebot.PrimeBot;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.capability.EnchantmentFingerprint;
import com.frameflags.unstablepvppractice.primebot.hazard.HazardPlan;
import com.frameflags.unstablepvppractice.primebot.tuning.SavedKitStore;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-tick recorder bridge for real players and PrimeBots.
 *
 * <p>State is captured for every participant at {@code START_SERVER_TICK},
 * before any bot pass writes rotation, movement or actions. The action is
 * attached later in the same tick, so a sample is always the state the tick's
 * action was chosen from, not the state after it landed. Mixing the two points
 * is what made bot attack rows read a post-swing cooldown while player rows
 * read a pre-swing one.
 *
 * <p>Human one-shot actions come from Fabric's public player callbacks. Players
 * driven by direct method calls, such as a VexBot fake player, never reach
 * those callbacks, so their swing, use, glide and attack labels are derived
 * from engine state transitions and {@code AFTER_DAMAGE} instead. Release is
 * inferred from {@code isUsingItem()} going true -> false and a hotbar change
 * from the selected slot moving during the tick. The PrimeBot path is exact
 * because the actuator reports the actions it actually drained.
 */
public final class RecordingService {

    public static final int TICK_RATE = 20;
    public static final int MAX_TICKS = 72_000;
    public static final String DIRECTORY = "logs/primebot-dataset";
    /**
     * Long enough to see a travel target 90 blocks out. The old 32-block cap
     * dropped the target from most of a cruise row, which is the one thing
     * those clips exist to teach.
     */
    private static final double OPPONENT_RANGE = 128.0;

    private static final Map<MinecraftServer, RecordingService> SERVICES =
            new ConcurrentHashMap<>();

    private final MinecraftServer server;
    private final Map<String, Pending> pending = new TreeMap<>();
    private final Map<String, Integer> airTicks = new TreeMap<>();
    /**
     * Human input flags outlive a single tick. Packets can be drained before
     * {@code START_SERVER_TICK}, so a flag written into a per-tick buffer is
     * lost when the buffer is replaced. These are consumed at the end tick.
     */
    private final Map<String, HumanFlags> humanFlags = new TreeMap<>();
    private final Map<String, Integer> lastSelectedSlot = new TreeMap<>();
    /**
     * Damage observed during the tick, keyed by victim, attached at the end
     * tick. The event fires mid-tick, after the victim's row was snapshotted.
     */
    private final Map<String, List<DamageState>> damageEvents = new TreeMap<>();
    /** Previous start-of-tick state, for engine-observed action edges. */
    private final Map<String, SelfState> lastState = new TreeMap<>();
    private RecordingWriter writer;
    private RecordingHeader header;
    private String label = "";
    private int ticks;

    private RecordingService(MinecraftServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    // ── Installation ────────────────────────────────────────────────────

    /**
     * Registers the tick, lifecycle and player-action listeners once.
     *
     * <p>Called before the manager's tick listeners so every snapshot is taken
     * before the bot passes. Bot actions are attached during the actuation
     * pass; every row is written at the end of the same tick.
     */
    public static void install() {
        ServerTickEvents.START_SERVER_TICK.register(RecordingService::onStartTick);
        ServerTickEvents.END_SERVER_TICK.register(RecordingService::onEndTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(RecordingService::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SERVICES.remove(server));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            HumanFlags flags = flagsFor(player);
            if (flags != null) flags.attack = true;
            return ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            HumanFlags flags = flagsFor(player);
            if (flags != null) flags.use = true;
            return TypedActionResult.pass(player.getStackInHand(hand));
        });
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            HumanFlags flags = flagsFor(player);
            if (flags != null) flags.use = true;
            return ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            HumanFlags flags = flagsFor(player);
            if (flags != null) flags.use = true;
            return ActionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            HumanFlags flags = flagsFor(player);
            if (flags != null) flags.swing = true;
            return ActionResult.PASS;
        });

        // AFTER_DAMAGE event does not exist in 1.21.1; damage tracking disabled
    }

    // ── Public API ──────────────────────────────────────────────────────

    public static Path datasetDirectory() {
        return Path.of(DIRECTORY);
    }

    public static Summary start(MinecraftServer server, String label, boolean includeBots)
            throws IOException {
        Objects.requireNonNull(server, "server");
        return SERVICES.computeIfAbsent(server, RecordingService::new)
                .startSession(label, includeBots);
    }

    public static Summary stop(MinecraftServer server, String reason) throws IOException {
        RecordingService service = SERVICES.get(server);
        return service == null ? null : service.stopSession(reason);
    }

    public static Optional<Summary> status(MinecraftServer server) {
        RecordingService service = SERVICES.get(server);
        if (service == null || service.writer == null) {
            return Optional.empty();
        }
        return Optional.of(new Summary(service.label, service.writer.path(),
                service.ticks, service.writer.samples(), true, "recording"));
    }

    /** True when the actuator should build an action record for this bot. */
    public static boolean isRecordingBots(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        RecordingService service = serviceFor(player);
        return service != null && service.writer != null
                && service.header != null && service.header.includeBots();
    }

    /**
     * Called by the actuator after the action queue drains. Attaches the
     * executed action to this tick's pre-action snapshot.
     */
    public static void noteBotTick(ServerPlayerEntity player, CombatAction action) {
        if (player == null || action == null) {
            return;
        }
        RecordingService service = serviceFor(player);
        if (service != null) {
            service.recordBot(player, action);
        }
    }

    /**
     * Called from the living-entity damage mixin. Attaches one applied damage
     * event to the victim's row for this tick.
     *
     * <p>Fabric API has no after-damage event on 1.21.1, so the mixin is the
     * only server-observable proof that a swing actually landed. Without it
     * every recorded attack reads as a miss and the learned thresholds are
     * trained on false data.
     *
     * @param victim the entity that took the damage
     * @param source the damage source (attacker, projectile owner, type)
     * @param amount the applied amount after armor and enchantments
     */
    public static void noteDamage(LivingEntity victim, DamageSource source, float amount) {
        if (!(victim instanceof PlayerEntity) || source == null || amount <= 0.0f) {
            return;
        }
        MinecraftServer victimServer = victim.getEntityWorld().getServer();
        RecordingService service = victimServer == null ? null : SERVICES.get(victimServer);
        if (service == null || service.writer == null) {
            return;
        }
        String victimName = victim.getName().getString();
        Entity attacker = source.getAttacker();
        String attackerName = attacker == null ? "" : attacker.getName().getString();
        service.damageEvents
                .computeIfAbsent(victimName, key -> new ArrayList<>())
                .add(new DamageState(attackerName, victimName, amount, amount,
                        false, source.getName()));
    }

    // ── Session lifecycle ───────────────────────────────────────────────

    private Summary startSession(String requestedLabel, boolean includeBots)
            throws IOException {
        if (writer != null) {
            throw new IllegalStateException("A recording is already active");
        }
        String slug = SavedKitStore.slugify(requestedLabel == null ? "" : requestedLabel);
        if (slug.isBlank()) {
            slug = "session";
        }
        Instant now = Instant.now();
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .withZone(ZoneOffset.UTC)
                .format(now);
        Path path = uniquePath(slug + "-" + stamp + ".jsonl");
        RecordingHeader newHeader = new RecordingHeader(
                RecordingHeader.CURRENT_VERSION, slug, TICK_RATE,
                now.toString(), includeBots, -1L);
        this.writer = new RecordingWriter(path, newHeader);
        this.header = newHeader;
        this.label = slug;
        this.ticks = 0;
        this.pending.clear();
        this.airTicks.clear();
        this.humanFlags.clear();
        this.lastSelectedSlot.clear();
        this.damageEvents.clear();
        this.lastState.clear();
        return new Summary(slug, path, 0, 0, true, "started");
    }

    private Path uniquePath(String fileName) {
        Path directory = datasetDirectory();
        Path path = directory.resolve(fileName);
        int suffix = 1;
        while (Files.exists(path)) {
            String base = fileName.endsWith(".jsonl")
                    ? fileName.substring(0, fileName.length() - ".jsonl".length())
                    : fileName;
            path = directory.resolve(base + "-" + suffix++ + ".jsonl");
        }
        return path;
    }

    private Summary stopSession(String reason) throws IOException {
        if (writer == null) {
            return null;
        }
        RecordingWriter current = writer;
        String stoppedLabel = label;
        int stoppedTicks = ticks;
        int stoppedSamples = current.samples();
        Path path = current.path();
        writer = null;
        header = null;
        pending.clear();
        airTicks.clear();
        humanFlags.clear();
        lastSelectedSlot.clear();
        damageEvents.clear();
        lastState.clear();
        try {
            current.closeSession(stoppedTicks, Instant.now().toString(), reason);
        } catch (IOException e) {
            try {
                current.abort();
            } catch (IOException ignored) {
                // The original failure is the useful one.
            }
            throw e;
        }
        return new Summary(stoppedLabel, path, stoppedTicks, stoppedSamples, false, reason);
    }

    private void stopQuietly(String reason) {
        try {
            stopSession(reason);
        } catch (IOException e) {
            PrimeBot.LOGGER.error("[PrimeBot] could not close recording", e);
        }
    }

    private void fail(String reason) {
        PrimeBot.LOGGER.error("[PrimeBot] recording stopped: {}", reason);
        RecordingWriter current = writer;
        writer = null;
        header = null;
        pending.clear();
        airTicks.clear();
        humanFlags.clear();
        lastSelectedSlot.clear();
        damageEvents.clear();
        lastState.clear();
        if (current != null) {
            try {
                current.abort();
            } catch (IOException e) {
                PrimeBot.LOGGER.error("[PrimeBot] could not abort recording writer", e);
            }
        }
    }

    // ── Tick bridge ─────────────────────────────────────────────────────

    private static void onStartTick(MinecraftServer server) {
        RecordingService service = SERVICES.get(server);
        if (service != null) {
            service.beginTick();
        }
    }

    private static void onEndTick(MinecraftServer server) {
        RecordingService service = SERVICES.get(server);
        if (service != null) {
            service.endTick();
        }
    }

    private static void onServerStopping(MinecraftServer server) {
        RecordingService service = SERVICES.get(server);
        if (service != null) {
            service.stopQuietly("server stopping");
        }
    }

    private void beginTick() {
        if (writer == null) {
            return;
        }
        if (ticks >= MAX_TICKS) {
            stopQuietly("max ticks");
            return;
        }
        damageEvents.clear();
        PrimeBotManager manager = PrimeBot.getManager(server);
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (player.isRemoved() || player.isSpectator()) {
                continue;
            }
            String name = player.getName().getString();
            // Server players never accumulate vanilla fallDistance, so a
            // falling crit has to be visible as consecutive airborne ticks.
            airTicks.put(name, player.isOnGround()
                    ? 0
                    : airTicks.getOrDefault(name, 0) + 1);
            PrimeBotPlayerEntity bot = manager == null
                    ? null
                    : manager.byName(name).orElse(null);
            if (bot != null) {
                if (header.includeBots()) {
                    String profile = bot.getTuningProfile() != null
                            ? bot.getTuningProfile().id() : "";
                    String kit = bot.getKit() != null ? bot.getKit().id() : "";
                    CombatSample sample = snapshot(player, "bot", profile, kit, CombatAction.NONE);
                    pending.put(name, new Pending(player, sample, false,
                            null, bot));
                }
                continue;
            }
            // 1.21.1 has no PlayerInput record; derive from movement state
            // (forwardSpeed/sidewaysSpeed are public on LivingEntity)
            // VexBot drives its fake players by direct method calls, so the
            // kind tag is how its rows stay distinguishable from a human's.
            String kind = player.getCommandTags().contains("vexbot")
                    ? "vexbot" : "player";
            CombatSample sample = snapshot(player, kind, "", "", CombatAction.NONE);
            pending.put(name, new Pending(player, sample,
                    player.isUsingItem(), null, null));
        }
    }

    private void endTick() {
        if (writer == null) {
            return;
        }
        for (Pending row : new ArrayList<>(pending.values())) {
            try {
                String name = row.player.getName().getString();
                CombatSample sample;
                if (row.bot != null) {
                    // A bot the manager did not actuate this tick has no
                    // action label; skip it instead of inventing one.
                    if (row.botAction == null) {
                        continue;
                    }
                    sample = row.sample.withAction(row.botAction);
                } else {
                    // Flags survive across ticks; consume this player's bucket
                    // now so an event that arrived mid-tick is not lost.
                    HumanFlags flags = humanFlags.remove(name);
                    if (flags == null) {
                        flags = new HumanFlags();
                    }
                    // Engine-state edges are the only action evidence for a
                    // player whose input never reaches a Fabric callback.
                    SelfState previous = lastState.get(name);
                    if (previous != null) {
                        if (row.sample.self().handSwinging()
                                && !previous.handSwinging()) {
                            flags.swing = true;
                        }
                        if (row.sample.self().usingItem()
                                && !previous.usingItem()) {
                            flags.use = true;
                        }
                        if (row.sample.self().gliding() && !previous.gliding()) {
                            flags.glide = true;
                        }
                    }
                    if (!row.player.isRemoved()) {
                        if (row.wasUsing && !row.player.isUsingItem()) {
                            flags.release = true;
                        }
                        // Compare against the previous tick, not this tick's
                        // start, so a slot packet drained before the tick
                        // still registers as a switch.
                        int selectedNow = row.player.getInventory().selectedSlot;
                        Integer previousSlot = lastSelectedSlot.put(name, selectedNow);
                        if (previousSlot != null && previousSlot != selectedNow) {
                            flags.inventory = true;
                            flags.hotbarSlot = selectedNow;
                        }
                    }
                    lastState.put(name, row.sample.self());
                    sample = row.sample.withAction(flags.build(row.player));
                }
                // Damage is attached to the victim's own row for both bot and
                // player kinds; it is the only proof a hit landed for a player
                // driven by direct method calls.
                sample = sample.withDamage(damageEvents.getOrDefault(name, List.of()));
                writer.sample(sample);
            } catch (IOException | RuntimeException e) {
                fail("write failed: " + e.getMessage());
                return;
            }
        }
        pending.clear();
        damageEvents.clear();
        ticks++;
    }

    private void recordBot(ServerPlayerEntity player, CombatAction action) {
        if (writer == null || header == null || !header.includeBots()) {
            return;
        }
        if (player.isRemoved()) {
            return;
        }
        String name = player.getName().getString();
        Pending row = pending.get(name);
        if (row == null || row.bot == null) {
            // The bot joined after this tick's snapshot; its first complete
            // row arrives next tick.
            return;
        }
        // The hazard pass runs after the pre-action snapshot, so the plan and
        // the goal winner only exist by the time the action queue drains.
        HazardPlan plan = row.bot.getHazard().getLastPlan();
        HazardState hazard = new HazardState(
                row.bot.getDecision().winner().name(),
                plan.action().name(),
                plan.baseX(), plan.baseY(), plan.baseZ(),
                row.bot.getHazard().hasPendingCrystal(),
                row.bot.getHazard().getDenials());
        pending.put(name, new Pending(row.player, row.sample.withHazard(hazard),
                false, action, row.bot));
    }

    // ── Snapshots ───────────────────────────────────────────────────────

    private CombatSample snapshot(ServerPlayerEntity player, String kind,
                                  String profile, String kit, CombatAction action) {
        return new CombatSample(ticks, server.getTicks(),
                player.getName().getString(), kind, profile, kit,
                selfState(player), opponentState(player), action, List.of(), null);
    }

    private SelfState selfState(ServerPlayerEntity player) {
        Vec3d position = player.getPos();
        Vec3d velocity = player.getVelocity();
        List<String> hotbar = new ArrayList<>(SelfState.HOTBAR_SIZE);
        List<String> hotbarEnchantments = new ArrayList<>(SelfState.HOTBAR_SIZE);
        for (int slot = 0; slot < SelfState.HOTBAR_SIZE; slot++) {
            ItemStack stack = player.getInventory().getStack(slot);
            hotbar.add(itemId(stack));
            hotbarEnchantments.add(EnchantmentFingerprint.of(stack));
        }
        List<String> armor = List.of(
                itemId(player.getEquippedStack(EquipmentSlot.HEAD)),
                itemId(player.getEquippedStack(EquipmentSlot.CHEST)),
                itemId(player.getEquippedStack(EquipmentSlot.LEGS)),
                itemId(player.getEquippedStack(EquipmentSlot.FEET)));
        return new SelfState(
                player.getHealth(),
                player.getHungerManager().getFoodLevel(),
                position.x, position.y, position.z,
                velocity.x, velocity.y, velocity.z,
                player.getYaw(), player.getPitch(),
                player.isOnGround(), player.isSprinting(), player.isSneaking(),
                player.isUsingItem(), player.getItemUseTime(),
                player.handSwinging, player.checkFallFlying(),
                player.getAttackCooldownProgress(0.5f),
                itemId(player.getMainHandStack()),
                player.getInventory().selectedSlot,
                player.getAbsorptionAmount(),
                airTicks.getOrDefault(player.getName().getString(), 0),
                itemId(player.getOffHandStack()),
                hotbar, hotbarEnchantments, armor, effects(player));
    }

    private static OpponentState opponentState(ServerPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        ServerPlayerEntity nearest = null;
        double bestSquared = OPPONENT_RANGE * OPPONENT_RANGE;
        // Co-op sessions put allies on one scoreboard team. Without this the
        // nearest ally wins the scan and the enemy is never encoded.
        Team team = player.getScoreboardTeam();
        for (ServerPlayerEntity other : (java.util.List<ServerPlayerEntity>) (java.util.List<?>) player.getEntityWorld().getPlayers()) {
            if (other == player || other.isRemoved() || !other.isAlive()
                    || other.isSpectator()) {
                continue;
            }
            Team otherTeam = other.getScoreboardTeam();
            if (team != null && otherTeam != null
                    && team.getName().equals(otherTeam.getName())) {
                continue;
            }
            double squared = eye.squaredDistanceTo(other.getEyePos());
            if (squared <= bestSquared) {
                bestSquared = squared;
                nearest = other;
            }
        }
        if (nearest == null) {
            return OpponentState.NONE;
        }

        Vec3d target = nearest.getEyePos();
        Vec3d delta = target.subtract(eye);
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float targetYaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float targetPitch = horizontal < 1e-6
                ? (delta.y > 0 ? -90.0f : 90.0f)
                : (float) Math.toDegrees(-Math.atan2(delta.y, horizontal));
        Vec3d relativeVelocity = nearest.getVelocity().subtract(player.getVelocity());

        return new OpponentState(
                true,
                delta.x, delta.y, delta.z,
                relativeVelocity.x, relativeVelocity.y, relativeVelocity.z,
                delta.length(),
                MathHelper.wrapDegrees(targetYaw - player.getYaw()),
                targetPitch - player.getPitch(),
                nearest.getHealth(),
                itemId(nearest.getMainHandStack()),
                nearest.isBlocking(),
                nearest.isSprinting(),
                nearest.isOnGround(),
                itemId(nearest.getOffHandStack()),
                nearest.getAbsorptionAmount(),
                nearest.isUsingItem(),
                nearest.getItemUseTime(),
                nearest.timeUntilRegen,
                effects(nearest));
    }

    private static List<EffectState> effects(ServerPlayerEntity player) {
        List<EffectState> effects = new ArrayList<>();
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            effects.add(new EffectState(
                    effect.getEffectType().getIdAsString(),
                    effect.getAmplifier(),
                    effect.getDuration()));
        }
        effects.sort(Comparator.comparing(EffectState::id));
        return effects;
    }

    private static String itemId(ItemStack stack) {
        return stack.isEmpty()
                ? "minecraft:air"
                : Registries.ITEM.getId(stack.getItem()).toString();
    }

    // ── Human event bridge ──────────────────────────────────────────────

    private static HumanFlags flagsFor(PlayerEntity player) {
        if (!(player instanceof ServerPlayerEntity serverPlayer)) {
            return null;
        }
        RecordingService service = serviceFor(serverPlayer);
        if (service == null || service.writer == null) {
            return null;
        }
        // Deliberately not keyed off the per-tick pending map: a packet drained
        // before START_SERVER_TICK would find no row and drop its flag.
        return service.humanFlags.computeIfAbsent(
                serverPlayer.getName().getString(), key -> new HumanFlags());
    }

    private static RecordingService serviceFor(ServerPlayerEntity player) {
        MinecraftServer playerServer = player.getEntityWorld().getServer();
        return playerServer == null ? null : SERVICES.get(playerServer);
    }

    // ── Records ─────────────────────────────────────────────────────────

    public record Summary(String label, Path path, int ticks, int samples,
                          boolean active, String reason) {
        public Summary {
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(reason, "reason");
        }
    }

    private record Pending(ServerPlayerEntity player, CombatSample sample,
                           boolean wasUsing,
                           CombatAction botAction, PrimeBotPlayerEntity bot) {
    }

    private static final class HumanFlags {
        private boolean attack;
        private boolean use;
        private boolean release;
        private boolean clearUse;
        private boolean swing;
        private boolean inventory;
        private boolean glide;
        private int hotbarSlot = -1;

        private CombatAction build(ServerPlayerEntity player) {
            CombatAction.Builder builder = new CombatAction.Builder();
            if (attack) builder.attack();
            if (use) builder.use();
            if (release) builder.release();
            if (clearUse) builder.clearUse();
            if (swing) builder.swing();
            if (inventory) builder.inventory();
            if (glide) builder.glide();
            if (hotbarSlot >= 0) builder.hotbarSlot(hotbarSlot);
            // Derive movement flags from the player's live state
            boolean fwd = player.forwardSpeed > 0;
            boolean bwd = player.forwardSpeed < 0;
            boolean lft = player.sidewaysSpeed > 0;
            boolean rgt = player.sidewaysSpeed < 0;
            return builder.build(fwd, bwd, lft, rgt, false,
                    player.isSneaking(), player.isSprinting());
        }
    }
}
