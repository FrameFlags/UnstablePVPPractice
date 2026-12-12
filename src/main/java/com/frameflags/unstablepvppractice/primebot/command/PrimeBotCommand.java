package com.frameflags.unstablepvppractice.primebot.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import com.frameflags.unstablepvppractice.primebot.PrimeBot;
import com.frameflags.unstablepvppractice.primebot.actuation.MovementIntent;
import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.actuation.RotationConstraints;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotManager;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.recording.RecordingService;
import com.frameflags.unstablepvppractice.primebot.simulation.DuelBatch;
import com.frameflags.unstablepvppractice.primebot.simulation.DuelRunner;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioDefinition;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioLibrary;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioResult;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioRunner;
import com.frameflags.unstablepvppractice.primebot.simulation.ScenarioService;
import com.frameflags.unstablepvppractice.primebot.simulation.SimulationValidationException;
import com.frameflags.unstablepvppractice.primebot.simulation.TraceBotState;
import com.frameflags.unstablepvppractice.primebot.simulation.TraceHit;
import com.frameflags.unstablepvppractice.primebot.simulation.TraceReplay;
import com.frameflags.unstablepvppractice.primebot.tuning.BotDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.BotProfile;
import com.frameflags.unstablepvppractice.primebot.tuning.KitCapture;
import com.frameflags.unstablepvppractice.primebot.tuning.KitDefinition;
import com.frameflags.unstablepvppractice.primebot.tuning.SavedKitStore;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningLoader;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningRegistry;
import com.frameflags.unstablepvppractice.primebot.tuning.TuningValidationException;

import net.minecraft.command.CommandRegistryAccess;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

/**
 * Registers the {@code /primebot} and {@code /pb} command trees:
 * <ul>
 *   <li>{@code spawn <name> [profile] [kit]} — spawn a bot at the sender's position</li>
 *   <li>{@code spawn <name> bot <id>} — spawn from a datapack bot template</li>
 *   <li>{@code remove <name>} — remove a named bot</li>
 *   <li>{@code removeall} — remove all bots</li>
 *   <li>{@code list} — list active bots with their profile and kit</li>
 *   <li>{@code profiles} — list loaded tuning profiles</li>
 *   <li>{@code kits} — list loaded kits</li>
 *   <li>{@code bots} — list loaded bot templates</li>
 *   <li>{@code givekit <bot>} — copy the sender's whole inventory to a bot</li>
 *   <li>{@code target <bot> [clear|<player>]} — pin or clear a bot's target</li>
 *   <li>{@code save_kit "<name>"} — save the sender's whole inventory as a kit</li>
 *   <li>{@code move <name> <forward> <strafe>} — set continuous movement</li>
 *   <li>{@code stop <name>} — stop movement</li>
 *   <li>{@code sprint <name> <boolean>} — set sprinting</li>
 *   <li>{@code sneak <name> <boolean>} — set sneaking</li>
 *   <li>{@code jump <name>} — request jump</li>
 *   <li>{@code look <name> <yaw> <pitch>} — rotate to angles</li>
 *   <li>{@code lookat <name>} — rotate to look at sender's eyes</li>
 *   <li>{@code slot <name> <slot>} — switch hotbar slot (0..8)</li>
 *   <li>{@code perception <name>} — dump the bot's perception snapshot</li>
 *   <li>{@code decision <name>} — dump the bot's decision snapshot</li>
 *   <li>{@code melee <name>} — dump the bot's melee state</li>
 *   <li>{@code defense <name>} — dump the bot's defense state</li>
 *   <li>{@code mace <name>} — dump the bot's mace opener state</li>
 *   <li>{@code pearl <name>} — dump the bot's offensive pearl state</li>
 *   <li>{@code navigation <name>} — dump the bot's navigation state</li>
 *   <li>{@code goto <name> <x> <y> <z>} — manually navigate a bot to a block</li>
 *   <li>{@code navstop <name>} — clear a bot's manual destination</li>
 *   <li>{@code scenario list|run <id>} — run a deterministic combat scenario</li>
 *   <li>{@code trace list|show <id> [tick]} — step through a saved trace</li>
 *   <li>{@code record [start <label> [bots]]|stop|status} — capture a dataset session</li>
 * </ul>
 *
 * Requires permission level for gamemasters (operators).
 */
public final class PrimeBotCommand {

    /** 30 seconds at 20 tps: long enough for a full duel, short enough to batch. */
    private static final int DUEL_MAX_TICKS = 600;

    private PrimeBotCommand() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher,
                                CommandRegistryAccess registryAccess,
                                CommandManager.RegistrationEnvironment environment) {

        // Both roots build their own node tree. Sharing one builder would let a
        // later registration mutate the first tree's children.
        dispatcher.register(tree("primebot"));
        dispatcher.register(tree("pb"));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> tree(String root) {
        // Any player can use the bot commands in their own singleplayer
        // world (a normal world has cheats off, so the old level-2 gate made
        // /pb unusable there). Dedicated servers keep the op requirement.
        return literal(root)
                .requires(source -> source.hasPermissionLevel(2)
                        || !source.getServer().isDedicated())

                // /primebot spawn <name> [profile] [kit]
                // /primebot spawn <name> bot <template>
                .then(literal("spawn")
                        .then(argument("name", StringArgumentType.word())
                                .executes(PrimeBotCommand::executeSpawn)
                                .then(argument("profile", StringArgumentType.word())
                                        .suggests(PrimeBotCommand::suggestProfileIds)
                                        .executes(PrimeBotCommand::executeSpawn)
                                        .then(argument("kit", StringArgumentType.word())
                                                .suggests(PrimeBotCommand::suggestKitIds)
                                                .executes(PrimeBotCommand::executeSpawn)))
                                .then(literal("bot")
                                        .then(argument("template", StringArgumentType.word())
                                                .suggests(PrimeBotCommand::suggestBotTemplateIds)
                                                .executes(PrimeBotCommand::executeSpawnTemplate)))))

                // /primebot remove <name>
                .then(literal("remove")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeRemove)))

                // /primebot removeall
                .then(literal("removeall")
                        .executes(PrimeBotCommand::executeRemoveAll))

                // /primebot respawn_bot <boolean>
                .then(literal("respawn_bot")
                        .then(argument("enabled", BoolArgumentType.bool())
                                .executes(PrimeBotCommand::executeRespawnBot)))

                // /primebot list
                .then(literal("list")
                        .executes(PrimeBotCommand::executeList))

                // /primebot scenario list|run <id>
                .then(literal("scenario")
                        .then(literal("list")
                                .executes(PrimeBotCommand::executeScenarioList))
                        .then(literal("run")
                                .then(argument("id", StringArgumentType.word())
                                        .suggests(PrimeBotCommand::suggestScenarioIds)
                                        .executes(PrimeBotCommand::executeScenarioRun))))

                // /primebot duel <profileA> <profileB> <seeds> [seed] [kit]
                .then(literal("duel")
                        .then(argument("profileA", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestProfileIds)
                                .then(argument("profileB", StringArgumentType.word())
                                        .suggests(PrimeBotCommand::suggestProfileIds)
                                        .then(argument("count",
                                                        IntegerArgumentType.integer(
                                                                DuelBatch.MIN_SEEDS,
                                                                DuelBatch.MAX_SEEDS))
                                                .executes(PrimeBotCommand::executeDuel)
                                                .then(argument("seed", LongArgumentType.longArg())
                                                        .executes(PrimeBotCommand::executeDuel)
                                                        .then(argument("kit", StringArgumentType.word())
                                                                .suggests(PrimeBotCommand::suggestKitIds)
                                                                .executes(PrimeBotCommand::executeDuel)))))))

                // /primebot trace list|show <id> [tick]
                .then(literal("trace")
                        .then(literal("list")
                                .executes(PrimeBotCommand::executeTraceList))
                        .then(literal("show")
                                .then(argument("id", StringArgumentType.word())
                                        .suggests(PrimeBotCommand::suggestTraceIds)
                                        .executes(ctx -> executeTraceShow(ctx, 0))
                                        .then(argument("tick", IntegerArgumentType.integer(0))
                                                .executes(ctx -> executeTraceShow(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "tick")))))))

                // /primebot profiles
                .then(literal("profiles")
                        .executes(PrimeBotCommand::executeProfiles))

                // /primebot kits
                .then(literal("kits")
                        .executes(PrimeBotCommand::executeKits))

                // /primebot bots
                .then(literal("bots")
                        .executes(PrimeBotCommand::executeBots))

                // /primebot givekit <bot>
                .then(literal("givekit")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeGiveKit)))

                // /primebot target <bot> [clear|<player>]
                .then(literal("target")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeTargetStatus)
                                .then(literal("clear")
                                        .executes(PrimeBotCommand::executeTargetClear))
                                .then(argument("player", StringArgumentType.word())
                                        .suggests(PrimeBotCommand::suggestOnlinePlayers)
                                        .executes(PrimeBotCommand::executeTargetSet))))

                // /primebot save_kit "<name>"
                .then(literal("save_kit")
                        .then(argument("name", StringArgumentType.string())
                                .executes(PrimeBotCommand::executeSaveKit)))

                // ── Phase 2 Actuation Testing Commands ───────────────────

                // /primebot move <name> <forward> <strafe>
                .then(literal("move")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("forward", FloatArgumentType.floatArg(-1.0f, 1.0f))
                                        .then(argument("strafe", FloatArgumentType.floatArg(-1.0f, 1.0f))
                                                .executes(PrimeBotCommand::executeMove)))))

                // /primebot stop <name>
                .then(literal("stop")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeStop)))

                // /primebot sprint <name> <boolean>
                .then(literal("sprint")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("enabled", BoolArgumentType.bool())
                                        .executes(PrimeBotCommand::executeSprint))))

                // /primebot sneak <name> <boolean>
                .then(literal("sneak")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("enabled", BoolArgumentType.bool())
                                        .executes(PrimeBotCommand::executeSneak))))

                // /primebot jump <name>
                .then(literal("jump")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeJump)))

                // /primebot look <name> <yaw> <pitch>
                .then(literal("look")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("yaw", FloatArgumentType.floatArg(-360.0f, 360.0f))
                                        .then(argument("pitch", FloatArgumentType.floatArg(-90.0f, 90.0f))
                                                .executes(PrimeBotCommand::executeLook)))))

                // /primebot lookat <name>
                .then(literal("lookat")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeLookAtSender)))

                // /primebot slot <name> <0..8>
                .then(literal("slot")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("slot", IntegerArgumentType.integer(0, 8))
                                        .executes(PrimeBotCommand::executeSlot))))

                // ── Phase 3 Perception Inspection Command ───────────────

                // /primebot perception <name>
                .then(literal("perception")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executePerception)))

                // ── Phase 5 Decision Inspection Command ─────────────────

                // /primebot decision <name>
                .then(literal("decision")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeDecision)))

                // ── Phase 6 Combat Inspection Command ───────────────────

                // /primebot melee <name>
                .then(literal("melee")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeMelee)))

                // ── Phase 7 Defense Inspection Command ──────────────────

                // /primebot defense <name>
                .then(literal("defense")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeDefense)))

                // ── Phase 9 Advanced Combat Inspection Commands ─────────

                // /primebot mace <name>
                .then(literal("mace")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeMace)))

                // /primebot pearl <name>
                .then(literal("pearl")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executePearl)))

                // ── Phase 10 Navigation Commands ────────────────────────

                // /primebot navigation <name>
                .then(literal("navigation")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeNavigation)))

                // /primebot goto <name> <x> <y> <z>
                .then(literal("goto")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .then(argument("x", DoubleArgumentType.doubleArg())
                                        .then(argument("y", DoubleArgumentType.doubleArg())
                                                .then(argument("z", DoubleArgumentType.doubleArg())
                                                        .executes(PrimeBotCommand::executeGoto))))))

                // /primebot navstop <name>
                .then(literal("navstop")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeNavStop)))

                // Phase 11 hazard inspection: /primebot hazard <name>

                // /primebot hazard <name>
                .then(literal("hazard")
                        .then(argument("name", StringArgumentType.word())
                                .suggests(PrimeBotCommand::suggestBotNames)
                                .executes(PrimeBotCommand::executeHazard)))

                // /primebot record | start <label> [bots] | stop | status
                .then(literal("record")
                        .executes(PrimeBotCommand::executeRecordQuickStart)
                        .then(literal("start")
                                .then(argument("label", StringArgumentType.string())
                                        .executes(ctx -> startRecording(ctx, false))
                                        .then(literal("bots")
                                                .executes(ctx -> startRecording(ctx, true)))))
                        .then(literal("stop")
                                .executes(PrimeBotCommand::executeRecordStop))
                        .then(literal("status")
                                .executes(PrimeBotCommand::executeRecordStatus)));
    }

    // ── Spawn ───────────────────────────────────────────────────────────

    private record SpawnOrigin(ServerWorld world, Vec3d pos) {}

    /**
     * A player spawns at their feet; a command block or a function spawns at
     * the source position. The fallback is what makes map-driven spawning work
     * without a second command path.
     */
    private static SpawnOrigin spawnOrigin(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player != null) {
            return new SpawnOrigin((net.minecraft.server.world.ServerWorld) player.getEntityWorld(), player.getPos());
        }
        ServerWorld world = source.getWorld() != null
                ? source.getWorld()
                : source.getServer().getOverworld();
        Vec3d pos = source.getPosition() != null
                ? source.getPosition()
                : Vec3d.ofBottomCenter(world.getLevelProperties().getSpawnPos());
        return new SpawnOrigin(world, pos);
    }

    private static int executeSpawn(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        String profileId = optionalString(ctx, "profile", "expert");
        String kitId = optionalString(ctx, "kit", "none");

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        TuningRegistry registry = TuningRegistry.active();
        Optional<BotProfile> profile = registry.profile(profileId);
        if (profile.isEmpty()) {
            source.sendError(Text.literal("Unknown profile '" + profileId + "'. Available: "
                    + String.join(", ", registry.profileIds().stream().sorted().toList())));
            return 0;
        }
        Optional<KitDefinition> kit = registry.kit(kitId);
        if (kit.isEmpty()) {
            source.sendError(Text.literal("Unknown kit '" + kitId + "'. Available: "
                    + String.join(", ", registry.kitIds().stream().sorted().toList())));
            return 0;
        }

        SpawnOrigin origin = spawnOrigin(source);
        PrimeBotManager.SpawnOutcome outcome =
                manager.spawn(name, origin.world(), origin.pos(), profile.get(), kit.get());

        if (outcome.ok()) {
            source.sendFeedback(() -> Text.literal("Spawned PrimeBot '" + name
                    + "' with profile '" + profile.get().id()
                    + "' and kit '" + kit.get().id() + "'"), true);
            return 1;
        } else {
            source.sendError(Text.literal(outcome.detail()));
            return 0;
        }
    }

    private static int executeSpawnTemplate(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        String templateId = StringArgumentType.getString(ctx, "template");

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        TuningRegistry registry = TuningRegistry.active();
        Optional<BotDefinition> definition = registry.bot(templateId);
        if (definition.isEmpty()) {
            source.sendError(Text.literal("Unknown bot template '" + templateId
                    + "'. Available: " + String.join(", ",
                    registry.botIds().stream().sorted().toList())));
            return 0;
        }

        SpawnOrigin origin = spawnOrigin(source);
        PrimeBotManager.SpawnOutcome outcome =
                manager.spawn(name, origin.world(), origin.pos(), definition.get());
        if (!outcome.ok()) {
            source.sendError(Text.literal(outcome.detail()));
            return 0;
        }

        source.sendFeedback(() -> Text.literal("Spawned PrimeBot '" + name
                + "' from template '" + definition.get().id() + "'"
                + (definition.get().teamless()
                        ? ""
                        : " on team '" + definition.get().team() + "'")), true);
        return 1;
    }

    // ── Remove ──────────────────────────────────────────────────────────

    private static int executeRemove(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        if (manager.remove(name)) {
            source.sendFeedback(() -> Text.literal("Removed PrimeBot '" + name + "'"), true);
            return 1;
        } else {
            source.sendError(Text.literal("No bot named '" + name + "' found"));
            return 0;
        }
    }

    // ── Remove All ──────────────────────────────────────────────────────

    private static int executeRemoveAll(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        int count = manager.removeAll();
        source.sendFeedback(() -> Text.literal("Removed " + count + " bot(s)"), true);
        return count;
    }

    private static int executeRespawnBot(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
        manager.setRespawnBots(enabled);
        source.sendFeedback(() -> Text.literal("Bots will " + (enabled ? "respawn" : "not respawn")
                + " after death"), true);
        return 1;
    }

    // ── List ────────────────────────────────────────────────────────────

    private static int executeList(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();

        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }

        if (manager.count() == 0) {
            source.sendFeedback(() -> Text.literal("No active PrimeBots"), false);
            return 0;
        }

        source.sendFeedback(() -> Text.literal("Active PrimeBots (" + manager.count() + "):")
                .formatted(Formatting.GOLD), false);

        for (PrimeBotPlayerEntity bot : manager.all()) {
            String posStr = bot.getEntity() != null
                    ? String.format("(%.1f, %.1f, %.1f)",
                    bot.getEntity().getX(),
                    bot.getEntity().getY(),
                    bot.getEntity().getZ())
                    : "(unknown)";

            MovementIntent mi = bot.getActuator().getMovementIntent();
            String actStr = String.format("move[fwd=%.1f, str=%.1f] rot[yaw=%.0f, pitch=%.0f]",
                    mi.forward(), mi.strafe(),
                    bot.getActuator().getRotation().getYaw(),
                    bot.getActuator().getRotation().getPitch());
            String tuningStr = "profile=" + bot.getTuningProfile().id()
                    + " kit=" + bot.getKit().id();

            source.sendFeedback(() -> Text.literal("  - ")
                    .append(Text.literal(bot.getName()).formatted(Formatting.AQUA))
                    .append(Text.literal(" " + posStr + " [" + bot.getLifecycle() + "] "
                                    + tuningStr + " ")
                            .formatted(Formatting.GRAY))
                    .append(Text.literal(actStr).formatted(Formatting.DARK_GRAY)), false);
        }

        return manager.count();
    }

    // ── Profiles ────────────────────────────────────────────────────────

    private static int executeProfiles(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        TuningRegistry registry = TuningRegistry.active();

        source.sendFeedback(() -> Text.literal("Profiles (" + registry.profileIds().size() + "):")
                .formatted(Formatting.GOLD), false);
        for (String id : registry.profileIds().stream().sorted().toList()) {
            BotProfile profile = registry.profile(id).orElseThrow();
            source.sendFeedback(() -> Text.literal("  " + id + " - "
                    + profile.humanization().describe()), false);
        }
        return registry.profileIds().size();
    }

    // ── Kits ────────────────────────────────────────────────────────────

    private static int executeKits(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        TuningRegistry registry = TuningRegistry.active();

        source.sendFeedback(() -> Text.literal("Kits (" + registry.kitIds().size() + "):")
                .formatted(Formatting.GOLD), false);
        for (String id : registry.kitIds().stream().sorted().toList()) {
            KitDefinition kit = registry.kit(id).orElseThrow();
            source.sendFeedback(() -> Text.literal("  " + id + " - items="
                    + kit.entries().size() + " hotbar=" + kit.selectedHotbar()), false);
        }
        return registry.kitIds().size();
    }

    // ── Bot templates ───────────────────────────────────────────────────

    private static int executeBots(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        TuningRegistry registry = TuningRegistry.active();

        source.sendFeedback(() -> Text.literal("Bot templates ("
                + registry.botIds().size() + "):").formatted(Formatting.GOLD), false);
        for (String id : registry.botIds().stream().sorted().toList()) {
            BotDefinition definition = registry.bot(id).orElseThrow();
            source.sendFeedback(() -> Text.literal("  " + id
                    + " - profile=" + definition.profileId()
                    + " kit=" + definition.kitId()
                    + " team=" + (definition.teamless() ? "-" : definition.team())), false);
        }
        return registry.botIds().size();
    }

    // ── In-game kit authoring ───────────────────────────────────────────

    private static int executeGiveKit(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        ServerPlayerEntity sender = source.getPlayer();
        if (sender == null) {
            source.sendError(Text.literal("Command must be run by a player"));
            return 0;
        }

        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            ServerPlayerEntity target = bot.getEntity();
            if (target == null || target.isRemoved()) {
                source.sendError(Text.literal("Bot '" + name + "' has no live entity"));
                return 0;
            }

            try {
                int copied = KitCapture.copyInventory(sender, target);
                source.sendFeedback(() -> Text.literal("Copied " + copied
                        + " slot(s) to '" + name + "'"), true);
                return 1;
            } catch (IllegalArgumentException e) {
                source.sendError(Text.literal("Could not copy inventory: " + e.getMessage()));
                return 0;
            }
        });
    }

    // ── Target control ──────────────────────────────────────────────────

    private static int executeTargetStatus(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            String focus = bot.getFocusTargetName();
            String detail = focus.isEmpty() ? "automatic" : "'" + focus + "'";
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "Target for '" + name + "': " + detail), false);
            return 1;
        });
    }

    private static int executeTargetClear(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            bot.setFocusTargetName("");
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "Cleared forced target for '" + name + "'; selection is automatic"), true);
            return 1;
        });
    }

    private static int executeTargetSet(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        String playerName = StringArgumentType.getString(ctx, "player");
        return withBot(ctx, name, bot -> {
            bot.setFocusTargetName(playerName);

            // The name is kept even when the player is offline: a harness sets
            // the target before the opponent joins, and the bot engages the
            // moment that player appears.
            ServerPlayerEntity online = ctx.getSource().getServer()
                    .getPlayerManager().getPlayer(playerName);
            if (online == null) {
                ctx.getSource().sendFeedback(() -> Text.literal("Forced '" + name
                        + "' to target '" + playerName
                        + "' (not online; engages when that player appears)")
                        .formatted(Formatting.YELLOW), false);
            } else {
                ctx.getSource().sendFeedback(() -> Text.literal(
                        "Forced '" + name + "' to target '" + playerName + "'"), true);
            }
            return 1;
        });
    }

    private static int executeSaveKit(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        ServerPlayerEntity sender = source.getPlayer();
        if (sender == null) {
            source.sendError(Text.literal("Command must be run by a player"));
            return 0;
        }

        TuningLoader loader = PrimeBot.getTuningLoader();
        Path directory = loader == null ? null : loader.savedKitDirectory();
        if (loader == null || directory == null) {
            source.sendError(Text.literal("Saved kits are not configured"));
            return 0;
        }

        String requested = StringArgumentType.getString(ctx, "name");
        String id = SavedKitStore.slugify(requested);
        if (id.isEmpty()) {
            source.sendError(Text.literal("Kit name must contain at least one letter or digit"));
            return 0;
        }

        TuningRegistry registry = TuningRegistry.active();
        if (registry.kit(id).isPresent() && !loader.hasSavedKit(id)) {
            source.sendError(Text.literal("Kit '" + id
                    + "' is already defined by a built-in or datapack"));
            return 0;
        }

        KitDefinition kit;
        try {
            kit = KitCapture.capture(sender, id);
        } catch (TuningValidationException e) {
            source.sendError(Text.literal("Could not capture kit: " + e.getMessage()));
            return 0;
        }

        Path file = directory.resolve(id + ".json");
        try {
            boolean installed = loader.saveKit(kit);
            if (installed) {
                source.sendFeedback(() -> Text.literal("Saved kit '" + id + "' to " + file), true);
            } else {
                source.sendFeedback(() -> Text.literal("Saved kit '" + id + "' to " + file
                        + " (a datapack kit with that id takes precedence)"), true);
            }
            return 1;
        } catch (IOException | RuntimeException e) {
            source.sendError(Text.literal("Could not save kit: " + e.getMessage()));
            return 0;
        }
    }

    // ── Actuation Execution Handlers ────────────────────────────────────

    private static int executeMove(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        float forward = FloatArgumentType.getFloat(ctx, "forward");
        float strafe = FloatArgumentType.getFloat(ctx, "strafe");

        return withBot(ctx, name, bot -> {
            bot.getActuator().move(forward, strafe);
            ctx.getSource().sendFeedback(() -> Text.literal("Set movement for '"
                    + name + "' to fwd=" + String.format("%.2f", forward)
                    + ", str=" + String.format("%.2f", strafe)), false);
            return 1;
        });
    }

    private static int executeStop(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            bot.getActuator().stopMoving();
            ctx.getSource().sendFeedback(() -> Text.literal("Stopped movement for '" + name + "'"), false);
            return 1;
        });
    }

    private static int executeSprint(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
        return withBot(ctx, name, bot -> {
            bot.getActuator().setSprinting(enabled);
            ctx.getSource().sendFeedback(() -> Text.literal("Set sprint for '"
                    + name + "' to " + enabled), false);
            return 1;
        });
    }

    private static int executeSneak(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
        return withBot(ctx, name, bot -> {
            bot.getActuator().setSneaking(enabled);
            ctx.getSource().sendFeedback(() -> Text.literal("Set sneak for '"
                    + name + "' to " + enabled), false);
            return 1;
        });
    }

    private static int executeJump(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            bot.getActuator().requestJump();
            ctx.getSource().sendFeedback(() -> Text.literal("Requested jump for '" + name + "'"), false);
            return 1;
        });
    }

    private static int executeLook(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        float yaw = FloatArgumentType.getFloat(ctx, "yaw");
        float pitch = FloatArgumentType.getFloat(ctx, "pitch");
        return withBot(ctx, name, bot -> {
            bot.getActuator().rotateTo(yaw, pitch);
            ctx.getSource().sendFeedback(() -> Text.literal("Set look target for '"
                    + name + "' to yaw=" + String.format("%.1f", yaw)
                    + ", pitch=" + String.format("%.1f", pitch)), false);
            return 1;
        });
    }

    private static int executeLookAtSender(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        ServerPlayerEntity sender = ctx.getSource().getPlayer();
        if (sender == null) {
            ctx.getSource().sendError(Text.literal("Command must be run by a player"));
            return 0;
        }

        return withBot(ctx, name, bot -> {
            ServerPlayerEntity botEntity = bot.getEntity();
            if (botEntity == null) return 0;
            bot.getActuator().lookAt(botEntity.getEyePos(), sender.getEyePos());
            ctx.getSource().sendFeedback(() -> Text.literal("Aiming '"
                    + name + "' at sender"), false);
            return 1;
        });
    }

    private static int executeSlot(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        int slot = IntegerArgumentType.getInteger(ctx, "slot");
        return withBot(ctx, name, bot -> {
            bot.getActuator().selectHotbarSlot(slot);
            ctx.getSource().sendFeedback(() -> Text.literal("Selected hotbar slot "
                    + slot + " for '" + name + "'"), false);
            return 1;
        });
    }

    // ── Perception Inspection ───────────────────────────────────────────

    private static int executePerception(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var state = bot.getWorldState();
            var engine = bot.getPerception();
            if (state == null) {
                ctx.getSource().sendFeedback(() -> Text.literal("[PrimeBot] No perception snapshot available yet for " + name).formatted(Formatting.YELLOW), false);
                return 1;
            }

            ctx.getSource().sendFeedback(() -> Text.literal("=== PrimeBot Perception: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Snapshot #%d | Tick: %d | Avg Latency: %.2f µs",
                    state.snapshotId(), state.tick(), engine.getAveragePerceptionTimeMicros()
            )).formatted(Formatting.AQUA), false);

            var self = state.self();
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Self: HP=%.1f/%.1f | Food=%d | Pos=(%.1f, %.1f, %.1f) | OnGround=%s",
                    self.health(), self.maxHealth(), self.foodLevel(),
                    self.pos() != null ? self.pos().x : 0, self.pos() != null ? self.pos().y : 0, self.pos() != null ? self.pos().z : 0,
                    self.onGround()
            )).formatted(Formatting.WHITE), false);

            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Entities: %d observed | Players: %d observed (%d visible) | Projectiles: %d",
                    state.totalEntityCount(), state.totalPlayerCount(), state.getVisiblePlayers().size(), state.projectiles().size()
            )).formatted(Formatting.GREEN), false);

            if (!state.players().isEmpty()) {
                state.getNearestPlayer().ifPresent(nearest -> ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                        "Nearest Player: %s | Dist=%.1fm | HP=%.1f | Vis=%s",
                        nearest.username(), nearest.distance(), nearest.health(), nearest.base().visibility()
                )).formatted(Formatting.YELLOW), false));
            }

            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Threats: %d active | Hazards: %d",
                    state.threats().size(), state.hazards().size()
            )).formatted(Formatting.RED), false);

            state.getHighestThreat().ifPresent(threat -> ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Top Threat: [%s] Severity=%.2f - %s",
                    threat.category(), threat.severity(), threat.description()
            )).formatted(Formatting.LIGHT_PURPLE), false));

            return 1;
        });
    }

    // ── Decision Inspection ─────────────────────────────────────────────

    private static int executeDecision(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var snapshot = bot.getDecision();
            if (snapshot.isEmpty()) {
                ctx.getSource().sendFeedback(() -> Text.literal(
                        "[PrimeBot] No decision published yet for " + name).formatted(Formatting.YELLOW), false);
                return 1;
            }

            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Decision: " + name + " ===").formatted(Formatting.GOLD), false);

            for (String line : snapshot.describe().split("\n")) {
                String text = line;
                ctx.getSource().sendFeedback(() -> Text.literal(text).formatted(Formatting.WHITE), false);
            }

            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Avg decision latency: %.1f µs over %d ticks",
                    bot.getDecisionEngine().getAverageDecisionMicros(),
                    bot.getDecisionEngine().getDecisionTicks()
            )).formatted(Formatting.AQUA), false);

            return 1;
        });
    }

    // ── Combat Inspection ───────────────────────────────────────────────

    private static int executeMelee(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var combat = bot.getCombat();
            var plan = combat.getLastPlan();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Melee: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "engaged=%s goal=%s target=%s",
                    combat.isEngaged(),
                    bot.getDecision().winner(),
                    combat.getLastTargetName())).formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "plan forward=%.2f sprint=%s jump=%s attack=%s crit=%s friendlySuppressed=%s",
                    plan.forward(), plan.sprint(), plan.jump(),
                    plan.attack(), plan.critExpected(), plan.friendlySuppressed()))
                    .formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "swings=%d crits=%d sprintSwings=%d jumps=%d whiffs=%d minCharge=%.3f suppressedTicks=%d jumpCd=%d",
                    combat.getSwings(), combat.getCritSwings(), combat.getSprintSwings(),
                    combat.getJumps(), combat.getWhiffs(), combat.getMinSwingCharge(),
                    combat.getFriendlySuppressedTicks(), combat.getJumpCooldownTicks()))
                    .formatted(Formatting.AQUA), false);
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "humanization=" + combat.getHumanization().describe())
                    .formatted(Formatting.AQUA), false);
            return 1;
        });
    }

    // ── Defense Inspection ──────────────────────────────────────────────

    private static int executeDefense(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var defense = bot.getDefense();
            var decision = bot.getDecision();
            var shield = defense.getLastShieldPlan();
            var clutch = defense.getLastClutchPlan();
            var consume = defense.getLastConsumePlan();
            String intent = decision.isEmpty() ? "IDLE" : decision.plan().intent().name();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Defense: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "intent=%s goal=%s blocking=%s guardWindow=%s",
                    intent, decision.winner(), bot.getEntity().isBlocking(),
                    defense.isGuardWindowOpen())).formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "shield plan=%s%s predicted=%.2f raises=%d lowers=%d axeLowers=%d",
                    shield.action(), shield.axeIncoming() ? "(axe)" : "",
                    defense.getLastPredictedCharge(), defense.getShieldRaises(),
                    defense.getShieldLowers(), defense.getAxeLowers()))
                    .formatted(Formatting.AQUA), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "break phase=%s ticks=%d starts=%d",
                    defense.getBreakPhase(), defense.getBreakPhaseTicks(),
                    defense.getBreakStarts())).formatted(Formatting.AQUA), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "clutch plan=%s slot=%d placements=%d pickups=%d",
                    clutch.action(), clutch.slot(),
                    defense.getWaterPlacements(), defense.getWaterPickups()))
                    .formatted(Formatting.AQUA), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "consume plan=%s slot=%d eats=%d splashes=%d cooldown=%d",
                    consume.action(), consume.slot(), defense.getEats(),
                    defense.getSplashes(), defense.getConsumeCooldownTicks()))
                    .formatted(Formatting.AQUA), false);
            for (String line : defense.getTraceLines()) {
                ctx.getSource().sendFeedback(() -> Text.literal(line).formatted(Formatting.DARK_GRAY), false);
            }
            return 1;
        });
    }

    // ── Advanced Combat Inspection ──────────────────────────────────────

    private static int executeMace(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var mace = bot.getMace();
            var plan = mace.getLastPlan();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Mace: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "phase=%s ticks=%d cooldown=%d engaged=%s difficulty=%s target=%s",
                    mace.getPhase(), mace.getPhaseTicks(), mace.getCooldownTicks(),
                    mace.isEngaged(), mace.getDifficulty(), mace.getLastTargetName()))
                    .formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "launches elytra=%d ground=%d | attempts=%d smashes=%d fallResets=%d recoveries=%d rechains=%d chunkGuards=%d missedRockets=%d aimJitter=%d",
                    mace.getElytraLaunches(), mace.getGroundLaunches(),
                    mace.getAttempts(), mace.getSmashes(), mace.getFallResets(),
                    mace.getRecoveries(), mace.getRechains(), mace.getChunkGuards(),
                    mace.getMissedRockets(), mace.getAimJitterTicks()))
                    .formatted(Formatting.AQUA), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "plan equip=%s unequip=%s glideStart=%s glideStop=%s firework=%s wind=%s mace=%s jump=%s attack=%s forward=%s aim=%s next=%s",
                    plan.equipElytra(), plan.unequipElytra(), plan.startGliding(),
                    plan.stopGliding(), plan.useFirework(), plan.useWindCharge(),
                    plan.selectMace(), plan.jump(), plan.attack(), plan.forward(),
                    plan.aim(), plan.nextPhase())).formatted(Formatting.AQUA), false);
            for (String line : mace.getTraceLines()) {
                ctx.getSource().sendFeedback(() -> Text.literal(line).formatted(Formatting.DARK_GRAY), false);
            }
            return 1;
        });
    }

    private static int executePearl(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var pearl = bot.getPearl();
            var aim = pearl.getLastAim();
            var landing = pearl.getLastLanding();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Pearl: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "cooldown=%d active=%s throws=%d target=%s",
                    pearl.getCooldownTicks(), pearl.isActive(), pearl.getThrows(),
                    pearl.getLastTargetName())).formatted(Formatting.WHITE), false);
            if (aim != null) {
                ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                        "aim yaw=%.1f pitch=%.1f flight=%d lead=(%.2f, %.2f, %.2f)",
                        aim.yaw(), aim.pitch(), aim.flightTicks(),
                        aim.leadPoint().x(), aim.leadPoint().y(), aim.leadPoint().z()))
                        .formatted(Formatting.AQUA), false);
            }
            if (landing != null) {
                ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                        "landing pos=(%.2f, %.2f, %.2f) vy=%.2f ticks=%d",
                        landing.point().x(), landing.point().y(), landing.point().z(),
                        landing.velocityY(), landing.ticks()))
                        .formatted(Formatting.AQUA), false);
            }
            for (String line : pearl.getTraceLines()) {
                ctx.getSource().sendFeedback(() -> Text.literal(line).formatted(Formatting.DARK_GRAY), false);
            }
            return 1;
        });
    }

    // ── Hazard Commands ─────────────────────────────────────────────────

    private static int executeHazard(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var hazard = bot.getHazard();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Hazard: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(hazard.describe())
                    .formatted(Formatting.WHITE), false);
            for (String line : hazard.getTraceLines()) {
                ctx.getSource().sendFeedback(() -> Text.literal(line)
                        .formatted(Formatting.DARK_GRAY), false);
            }
            return 1;
        });
    }

    // ── Recording Commands ──────────────────────────────────────────────

    /**
     * Bare {@code /pb record}: the sender's name is the label, so a hosted
     * session groups clips per player. Bots are included so a spawned
     * opponent lands in the same file.
     */
    private static int executeRecordQuickStart(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        ServerPlayerEntity player = source.getPlayer();
        String label = player == null ? "session" : player.getName().getString();
        return startRecording(source, label, true);
    }

    private static int startRecording(CommandContext<ServerCommandSource> ctx, boolean includeBots) {
        return startRecording(ctx.getSource(),
                StringArgumentType.getString(ctx, "label"), includeBots);
    }

    private static int startRecording(ServerCommandSource source, String label, boolean includeBots) {
        try {
            RecordingService.Summary summary =
                    RecordingService.start(source.getServer(), label, includeBots);
            source.sendFeedback(() -> Text.literal("Recording '" + summary.label() + "' -> "
                    + summary.path() + (includeBots
                    ? " (players + bots, max " + RecordingService.MAX_TICKS + " ticks)"
                    : " (players only, max " + RecordingService.MAX_TICKS + " ticks)"))
                    .formatted(Formatting.GOLD), false);
            return 1;
        } catch (IOException | IllegalStateException e) {
            source.sendError(Text.literal("Could not start recording: " + e.getMessage()));
            return 0;
        }
    }

    private static int executeRecordStop(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        RecordingService.Summary summary;
        try {
            summary = RecordingService.stop(source.getServer(), "stopped");
        } catch (IOException e) {
            source.sendError(Text.literal("Could not close recording: " + e.getMessage()));
            return 0;
        }
        if (summary == null) {
            source.sendError(Text.literal("No recording is active"));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Recording stopped: " + summary.samples()
                + " samples over " + summary.ticks() + " ticks -> " + summary.path())
                .formatted(Formatting.GOLD), false);
        return 1;
    }

    private static int executeRecordStatus(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        Optional<RecordingService.Summary> status =
                RecordingService.status(source.getServer());
        if (status.isEmpty()) {
            source.sendFeedback(() -> Text.literal("No recording is active"), false);
            return 0;
        }
        RecordingService.Summary summary = status.get();
        source.sendFeedback(() -> Text.literal("Recording '" + summary.label() + "': "
                + summary.samples() + " samples, " + summary.ticks() + " ticks -> "
                + summary.path()).formatted(Formatting.GOLD), false);
        return 1;
    }

    // ── Navigation Commands ─────────────────────────────────────────────

    private static int executeNavigation(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            var nav = bot.getNavigation();
            var plan = nav.getPlan();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "=== PrimeBot Navigation: " + name + " ===").formatted(Formatting.GOLD), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "status=%s manual=%s target=%s goal=%s sub=%s detail=%s",
                    nav.getStatus(), nav.isManual(),
                    nav.getTargetName().isEmpty() ? "-" : nav.getTargetName(),
                    plan.goal(), plan.subGoal(), nav.getDetail()))
                    .formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "searches=%d replans=%d jumps=%d stucks=%d failures=%d waypoints=%d reached=%d",
                    nav.getSearches(), nav.getReplans(), nav.getJumps(),
                    nav.getStucks(), nav.getFailures(), nav.getWaypointsPassed(),
                    nav.getReachedGoals())).formatted(Formatting.WHITE), false);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "search last=%.3f ms avg=%.3f ms peak=%.3f ms | path=%d remaining=%d next=%s cost=%.1f",
                    nav.getLastSearchNanos() / 1_000_000.0,
                    nav.getAverageSearchNanos() / 1_000_000.0,
                    nav.getPeakSearchNanos() / 1_000_000.0,
                    plan.path().size(), plan.waypointsRemaining(), plan.nextMove(),
                    plan.remainingCost())).formatted(Formatting.AQUA), false);
            if (!nav.getLastFailure().isEmpty()) {
                ctx.getSource().sendFeedback(() -> Text.literal(
                        "last failure: " + nav.getLastFailure()).formatted(Formatting.RED), false);
            }
            for (String line : nav.getTraceLines()) {
                ctx.getSource().sendFeedback(() -> Text.literal(line).formatted(Formatting.DARK_GRAY), false);
            }
            return 1;
        });
    }

    private static int executeGoto(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        double x = DoubleArgumentType.getDouble(ctx, "x");
        double y = DoubleArgumentType.getDouble(ctx, "y");
        double z = DoubleArgumentType.getDouble(ctx, "z");
        return withBot(ctx, name, bot -> {
            var cell = bot.getNavigation().setManualGoal(x, y, z);
            ctx.getSource().sendFeedback(() -> Text.literal(String.format(
                    "Navigating %s to (%.2f, %.2f, %.2f) cell %s",
                    name, x, y, z, cell)).formatted(Formatting.GREEN), false);
            return 1;
        });
    }

    private static int executeNavStop(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        return withBot(ctx, name, bot -> {
            bot.getNavigation().clearManualGoal();
            bot.getActuator().stopMoving();
            ctx.getSource().sendFeedback(() -> Text.literal(
                    "Stopped navigation for " + name).formatted(Formatting.GREEN), false);
            return 1;
        });
    }

    // ── Helper ──────────────────────────────────────────────────────────

    private static String optionalString(CommandContext<ServerCommandSource> ctx,
                                         String name,
                                         String fallback) {
        try {
            return StringArgumentType.getString(ctx, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static long optionalLong(CommandContext<ServerCommandSource> ctx,
                                     String name,
                                     long fallback) {
        try {
            return LongArgumentType.getLong(ctx, name);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static int withBot(CommandContext<ServerCommandSource> ctx, String name, java.util.function.ToIntFunction<PrimeBotPlayerEntity> consumer) {
        PrimeBotManager manager = PrimeBot.getManager(ctx.getSource().getServer());
        if (manager == null) {
            ctx.getSource().sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }
        Optional<PrimeBotPlayerEntity> bot = manager.byName(name);
        if (bot.isEmpty()) {
            ctx.getSource().sendError(Text.literal("No bot named '" + name + "' found"));
            return 0;
        }
        return consumer.applyAsInt(bot.get());
    }

    // ── Scenarios and traces ────────────────────────────────────────────

    private static int executeScenarioList(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        Map<String, ScenarioDefinition> scenarios =
                ScenarioLibrary.load(source.getServer().getResourceManager());
        if (scenarios.isEmpty()) {
            source.sendFeedback(() -> Text.literal("No scenarios loaded"), false);
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Scenarios (" + scenarios.size() + "):"), false);
        for (ScenarioDefinition scenario : scenarios.values()) {
            String line = "  " + scenario.id() + " - " + scenario.bots().size()
                    + " bots, " + scenario.maxTicks() + " ticks"
                    + (scenario.description() == null ? "" : " - " + scenario.description());
            source.sendFeedback(() -> Text.literal(line), false);
        }
        return scenarios.size();
    }

    private static int executeScenarioRun(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }
        if (ScenarioService.isBusy()) {
            source.sendError(Text.literal("A scenario run is already active"));
            return 0;
        }
        String id = StringArgumentType.getString(ctx, "id");
        Map<String, ScenarioDefinition> scenarios =
                ScenarioLibrary.load(source.getServer().getResourceManager());
        ScenarioDefinition scenario = scenarios.get(id);
        if (scenario == null) {
            source.sendError(Text.literal("Unknown scenario '" + id + "'. Available: "
                    + String.join(", ", scenarios.keySet())));
            return 0;
        }

        SpawnOrigin origin = spawnOrigin(source);
        ScenarioRunner runner;
        try {
            runner = ScenarioService.start(source.getServer(), manager,
                    origin.world(), origin.pos(), List.of(scenario), false);
        } catch (IllegalStateException e) {
            source.sendError(Text.literal(e.getMessage()));
            return 0;
        }
        runner.onComplete(() -> {
            for (ScenarioResult result : runner.results()) {
                if (result.passed()) {
                    source.sendFeedback(() -> Text.literal("Scenario '" + result.scenarioId()
                            + "' passed; trace: " + result.tracePath()), false);
                } else {
                    source.sendError(Text.literal("Scenario '" + result.scenarioId()
                            + "' FAILED: " + String.join(" | ", result.mismatches())));
                }
            }
        });
        source.sendFeedback(() -> Text.literal("Running scenario '" + id + "' for "
                + scenario.maxTicks() + " ticks"), false);
        return 1;
    }

    private static int executeDuel(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        PrimeBotManager manager = PrimeBot.getManager(source.getServer());
        if (manager == null) {
            source.sendError(Text.literal("PrimeBot manager not available"));
            return 0;
        }
        if (ScenarioService.isBusy()) {
            source.sendError(Text.literal("A simulation run is already active"));
            return 0;
        }

        String profileA = StringArgumentType.getString(ctx, "profileA");
        String profileB = StringArgumentType.getString(ctx, "profileB");
        int seeds = IntegerArgumentType.getInteger(ctx, "count");
        long seed = optionalLong(ctx, "seed", DuelBatch.DEFAULT_SEED);

        TuningRegistry registry = TuningRegistry.active();
        BotProfile first = registry.profile(profileA).orElse(null);
        BotProfile second = registry.profile(profileB).orElse(null);
        if (first == null || second == null) {
            source.sendError(Text.literal("Unknown profile '"
                    + (first == null ? profileA : profileB) + "'. Available: "
                    + String.join(", ", registry.profileIds())));
            return 0;
        }
        // Kit is a trailing optional argument so the old three- and four-argument
        // forms keep working; the tuner always passes it to sweep kits.
        String kitId = optionalString(ctx, "kit", "duelist");
        KitDefinition kit = registry.kit(kitId).orElse(null);
        if (kit == null) {
            source.sendError(Text.literal("Unknown kit '" + kitId + "'. Available: "
                    + String.join(", ", registry.kitIds())));
            return 0;
        }

        List<DuelBatch.DuelPlan> plans = DuelBatch.mirror(profileA, kit.id(),
                profileB, kit.id(), seeds, seed);
        SpawnOrigin origin = spawnOrigin(source);
        Vec3d arenaCenter = origin.pos().add(12.0, 0.0, 0.0);

        DuelRunner runner;
        try {
            runner = ScenarioService.startDuel(source.getServer(), manager,
                    origin.world(), arenaCenter, plans, DUEL_MAX_TICKS, "Duel", true);
        } catch (IllegalStateException e) {
            source.sendError(Text.literal(e.getMessage()));
            return 0;
        }
        runner.onComplete(() -> reportDuel(source, runner, profileA, profileB, seeds));

        Path output = ScenarioService.traceDirectory().resolve("duels.jsonl");
        source.sendFeedback(() -> Text.literal("Running " + plans.size() + " duels ("
                + seeds + " seeds, mirrored) in the arena at "
                + String.format(Locale.ROOT, "%.1f %.1f %.1f",
                        arenaCenter.x, arenaCenter.y, arenaCenter.z)
                + "; results: " + output), false);
        return 1;
    }

    private static void reportDuel(ServerCommandSource source, DuelRunner runner,
                                   String profileA, String profileB, int seeds) {
        if (runner.failure() != null) {
            source.sendError(Text.literal("Duel batch failed: " + runner.failure()));
            return;
        }
        DuelBatch.DuelSummary summary =
                DuelBatch.summarize(profileA, profileB, runner.results());
        boolean mirror = profileA.equals(profileB);
        String labelA = mirror ? "first slot" : profileA;
        String labelB = mirror ? "second slot" : profileB;
        Path output = ScenarioService.traceDirectory().resolve("duels.jsonl");
        String line = String.format(Locale.ROOT,
                "Duel %s vs %s: %d fights, %s %d - %d %s, draws %d; "
                        + "win rate %.1f%% (95%% CI %.1f-%.1f%%); elo %+.1f%s; file %s",
                profileA, profileB, summary.total(), labelA, summary.winsA(),
                summary.winsB(), labelB, summary.draws(),
                summary.winRateA() * 100.0, summary.intervalLow() * 100.0,
                summary.intervalHigh() * 100.0, summary.eloDeltaA(),
                mirror ? " (self-play, not rated)" : "", output);
        source.sendFeedback(() -> Text.literal(line), false);
        if (summary.total() != seeds * 2) {
            source.sendError(Text.literal("Duel batch finished " + summary.total()
                    + " of " + (seeds * 2) + " fights"));
        }
    }

    private static int executeTraceList(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource source = ctx.getSource();
        List<String> ids;
        try {
            ids = ScenarioService.savedTraceIds();
        } catch (IOException e) {
            source.sendError(Text.literal("Could not read traces: " + e.getMessage()));
            return 0;
        }
        if (ids.isEmpty()) {
            source.sendFeedback(() -> Text.literal("No saved traces in "
                    + ScenarioService.traceDirectory()), false);
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Traces (" + ids.size() + ") in "
                + ScenarioService.traceDirectory() + ":"), false);
        for (String id : ids) {
            source.sendFeedback(() -> Text.literal("  " + id), false);
        }
        return ids.size();
    }

    private static int executeTraceShow(CommandContext<ServerCommandSource> ctx, int tick) {
        ServerCommandSource source = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id");
        if (!ScenarioService.traceExists(id)) {
            source.sendError(Text.literal("No saved trace for '" + id + "'"));
            return 0;
        }
        TraceReplay replay;
        try {
            replay = ScenarioService.readTrace(id);
        } catch (IOException | SimulationValidationException e) {
            source.sendError(Text.literal("Could not read trace '" + id + "': " + e.getMessage()));
            return 0;
        }

        int shownTick = tick > 0 ? tick : (replay.end() == null ? 0 : replay.end().tick());
        source.sendFeedback(() -> Text.literal("Trace '" + id + "': "
                + replay.ticks().size() + " ticks, " + replay.hits().size()
                + " hits, showing tick " + shownTick), false);
        for (TraceBotState state : replay.stateAt(shownTick)) {
            source.sendFeedback(() -> Text.literal("  " + state.name() + " " + state.goal()
                    + " hp=" + round2(state.health())
                    + " at " + round2(state.x()) + ", " + round2(state.y())
                    + ", " + round2(state.z())), false);
        }
        for (TraceHit hit : replay.hitsThrough(shownTick)) {
            source.sendFeedback(() -> Text.literal("  tick " + hit.tick() + ": "
                    + hit.attacker() + " -> " + hit.victim()
                    + " (" + round2(hit.damage()) + ")"), false);
        }
        return 1;
    }

    private static String round2(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    // ── Tab completion ──────────────────────────────────────────────────

    private static CompletableFuture<Suggestions> suggestBotNames(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        PrimeBotManager manager = PrimeBot.getManager(ctx.getSource().getServer());
        if (manager != null) {
            for (String name : manager.names()) {
                if (name.toLowerCase().startsWith(builder.getRemainingLowerCase())) {
                    builder.suggest(name);
                }
            }
        }
        return builder.buildFuture();
    }

    /** Online players only; PrimeBot bots count because they are real server players. */
    private static CompletableFuture<Suggestions> suggestOnlinePlayers(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        for (ServerPlayerEntity player : ctx.getSource().getServer()
                .getPlayerManager().getPlayerList()) {
            String name = player.getGameProfile() == null
                    ? null
                    : player.getName().getString();
            if (name != null && name.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(name);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestProfileIds(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        for (String id : TuningRegistry.active().profileIds()) {
            if (id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestKitIds(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        for (String id : TuningRegistry.active().kitIds()) {
            if (id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestBotTemplateIds(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        for (String id : TuningRegistry.active().botIds()) {
            if (id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestScenarioIds(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        for (String id : ScenarioLibrary.load(ctx.getSource().getServer().getResourceManager())
                .keySet()) {
            if (id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(id);
            }
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestTraceIds(
            CommandContext<ServerCommandSource> ctx,
            SuggestionsBuilder builder) {

        String remaining = builder.getRemainingLowerCase();
        try {
            for (String id : ScenarioService.savedTraceIds()) {
                if (id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(id);
                }
            }
        } catch (IOException e) {
            PrimeBot.LOGGER.debug("[PrimeBot] could not list traces for suggestions", e);
        }
        return builder.buildFuture();
    }
}
