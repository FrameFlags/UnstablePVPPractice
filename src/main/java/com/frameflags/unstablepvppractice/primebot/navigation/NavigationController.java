package com.frameflags.unstablepvppractice.primebot.navigation;

import com.frameflags.unstablepvppractice.primebot.actuation.MovementIntent;
import com.frameflags.unstablepvppractice.primebot.actuation.PrimeBotActuator;
import com.frameflags.unstablepvppractice.primebot.decision.DecisionSnapshot;
import com.frameflags.unstablepvppractice.primebot.decision.GoalContextFactory;
import com.frameflags.unstablepvppractice.primebot.decision.GoalType;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;

import com.frameflags.unstablepvppractice.primebot.perception.observation.HazardObservation;

import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Per-bot navigation controller: the Minecraft bridge between the pure 3D A*
 * and the actuator.
 *
 * <p>Pipeline position is deliberate: perception → decision → defense → combat
 * → <b>navigation</b> → actuation. Navigation runs after combat because it may
 * need to override melee's straight-line approach, and before actuation because
 * the actuator is the only writer. While the mace opener is engaged, or the bot
 * is gliding, navigation writes nothing at all: those systems own movement and
 * must not be fought mid-flight.
 *
 * <h2>Target rules</h2>
 * <ul>
 *   <li>A manual {@code /primebot goto} target always wins.</li>
 *   <li>Otherwise a winner that has to reach the target before it can act is
 *       navigated to: {@code MELEE_ENGAGE}, {@code SHIELD_BREAK},
 *       {@code PURSUIT} and {@code EXPLOSIVE_ASSAULT}.</li>
 *   <li>{@code SUSTAIN} walks the plan's standoff instead: eating at sword
 *       range is free damage, and no other pass moves the bot while it eats.</li>
 *   <li>Inside handoff range the route is dropped. Melee steers the melee
 *       winners itself; for {@code EXPLOSIVE_ASSAULT} navigation stops the
 *       bot only while the hazard queue holds an action, otherwise melee
 *       steers again.</li>
 * </ul>
 *
 * <h2>Budget</h2>
 * <p>The solver expands {@link NavigationConfig#nodeBudget()} nodes per tick and
 * keeps its open set between ticks. A search has a wall-clock deadline of
 * {@link #SEARCH_TICK_LIMIT} ticks as well, because a frozen bot is worse than
 * an unfinished search. Measured advance() cost is kept for diagnostics.
 *
 * <h2>Anti-stuck</h2>
 * <p>A progress window samples every {@link #STUCK_WINDOW_TICKS} ticks. The
 * first unproductive window backs off for a run-up, the second drops the route
 * and replans, and the fourth fails the route into a bounded cooldown. This is
 * the same escalation a player performs when a jump does not clear a ledge.
 * The window counter survives a replan on purpose: resetting it in
 * {@code startSearch} would make the failure step unreachable.
 */
public final class NavigationController {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    /** Melee owns movement inside this eye-to-feet distance. */
    public static final double HANDOFF_RANGE = 3.0;

    /**
     * Minimum ground a sustain retreat covers. Without it a bot just inside
     * the 8-block bubble gets a destination inside the arrival radius and
     * stands still until it dies.
     */
    private static final double SUSTAIN_RETREAT_STEP = 4.0;

    /** A target that moved further than this invalidates the current route. */
    private static final double GOAL_MOVE_DISTANCE = 2.5;

    /**
     * How far off the enemy the gaze may be before a retreat stops trusting it.
     *
     * <p>Melee writes the aim, but stands down on ticks where the hazard pass
     * queued actions, which is exactly when a charged-anchor flee runs. Past this
     * angle the heading is stale and a backpedal from it is a guess.
     */
    private static final double MAX_GAZE_ERROR = 35.0;

    private static final int STUCK_WINDOW_TICKS = 10;
    private static final double STUCK_PROGRESS = 0.30;
    private static final int FAIL_COOLDOWN_TICKS = 30;
    private static final int SEARCH_TICK_LIMIT = 80;

    private static final double WAYPOINT_RADIUS = 0.9;
    private static final double WAYPOINT_VERTICAL = 0.9;
    private static final double SWIM_VERTICAL = 1.0;
    private static final double JUMP_TAKEOFF_RADIUS = 0.55;
    private static final double SPRINT_REMAINING = 1.5;
    private static final double GOAL_RADIUS = 1.5;

    /**
     * A failed jump must be retried. Landing back on the takeoff cell means
     * the arc missed, and a permanent "already jumped" flag would leave the
     * bot pressed against the ledge until the watchdog replans. Two seconds
     * is longer than any jump arc and short enough to keep a stuck route
     * moving.
     */
    private static final int JUMP_RETRY_TICKS = 10;

    /** Run-up length after an unproductive progress window. */
    private static final int BACKOFF_TICKS = 8;

    /**
     * Charged-anchor escape distances. A four-charge anchor clears roughly a
     * four-block radius, so the trigger sits outside the blast and the
     * destination adds six more blocks of clearance. The latch keeps the bot
     * moving after the anchor detonates and disappears from perception, which
     * would otherwise look like "no target" on the very tick the explosion is
     * still resolving.
     */
    private static final double BLAST_FLEE_TRIGGER = 7.0;
    private static final double BLAST_FLEE_DESTINATION = 10.0;
    private static final int BLAST_FLEE_LATCH_TICKS = 20;

    private static final int TRACE_LIMIT = 160;

    private final NavigationConfig config;
    private final NavigationSolver solver;
    private final NavigationSectorGuide guide;
    private final NavigationWorldView view;
    private final BlastFleeSolver blastFleeSolver = new BlastFleeSolver();

    private NavigationStatus status = NavigationStatus.IDLE;
    private NavCell manualGoal;
    private NavCell goal;
    private NavCell subGoal;
    private NavCell searchStart;
    private String targetName = "";
    /** Set while a retreat is backpedalling, so the facing gate stays sticky. */
    private boolean backpedaling;
    private boolean manual;
    // Set while a charged anchor is inside the blast window; overrides the
    // combat chase because standing still to swing is what kills the bot.
    private Vec3d blastAnchor;
    private int blastLatch;
    private NavCell fleeGoal;
    // A partial route stops at the last loaded cell. It must chain another
    // search instead of being reported as arrival at the sector goal.
    private boolean partialRoute;
    private List<NavigationStep> path = List.of();
    private int waypointIndex;
    private int cooldownTicks;
    private int searchTicks;
    private int swimPulse;
    private int backoffTicks;
    private int jumpCooldown;
    private String detail = "idle";

    private Vec3d progressAnchor = Vec3d.ZERO;
    private int progressTicks;
    private int stuckWindows;

    private long ticks;
    private long navigatedTicks;
    private long searches;
    private long replans;
    private long jumps;
    private long stucks;
    private long waypoints;
    private long reached;
    private long failures;
    private long lastSearchNanos;
    private long peakSearchNanos;
    private long totalSearchNanos;
    private long searchSamples;
    private String lastFailure = "";
    private NavigationPlan lastPlan = NavigationPlan.IDLE;

    private final ArrayDeque<String> trace = new ArrayDeque<>();

    public NavigationController() {
        this(NavigationConfig.defaults(), NavigationSectorGuide.defaults());
    }

    public NavigationController(NavigationConfig config, NavigationSectorGuide guide) {
        this.config = config;
        this.solver = new NavigationSolver(config);
        this.guide = guide;
        this.view = new NavigationWorldView();
    }

    // ── Public target controls ──────────────────────────────────────────

    /**
     * Sets a manual destination. The cell is snapped to a standable spot on
     * the next tick, once the world view is live.
     *
     * @return the raw target cell (before snapping)
     */
    public NavCell setManualGoal(double x, double y, double z) {
        NavCell cell = NavCell.containing(x, y, z);
        this.manualGoal = cell;
        this.manual = true;
        this.targetName = "manual";
        clearRoute();
        detail = "manual goal " + cell;
        return cell;
    }

    /** Clears the manual destination and any route to it. */
    public void clearManualGoal() {
        this.manualGoal = null;
        this.manual = false;
        clearRoute();
        detail = "manual goal cleared";
    }

    public boolean hasManualGoal() {
        return manualGoal != null;
    }

    public NavCell getManualGoal() {
        return manualGoal;
    }

    // ── Tick ────────────────────────────────────────────────────────────

    /**
     * Executes the navigation pass for one bot.
     *
     * @param self        live player entity
     * @param state       this tick's perception snapshot (may be null)
     * @param selfTeam    scoreboard team name, {@code ""} for none
     * @param decision    this tick's decision snapshot (may be null)
     * @param actuator    the bot's actuator
     * @param maceEngaged the mace opener currently owns movement
     * @param gliding     the bot is elytra-gliding
     * @param crystalPending the hazard pass is waiting to detonate its own
     *                       crystal; the blast was priced at this position
     * @param ownAnchor   the anchor this bot placed and has not detonated
     */
    public void tick(ServerPlayerEntity self,
                     WorldState state,
                     String selfTeam,
                     DecisionSnapshot decision,
                     PrimeBotActuator actuator,
                     boolean maceEngaged,
                     boolean gliding,
                     boolean crystalPending,
                     BlockPos ownAnchor) {
        ticks++;
        try {
            if (self == null || self.isRemoved() || !self.isAlive() || actuator == null) {
                reset();
                return;
            }

            if (maceEngaged || gliding) {
                if (status != NavigationStatus.SUSPENDED) {
                    clearRoute();
                    detail = maceEngaged ? "suspended: mace engaged" : "suspended: gliding";
                    trace(detail);
                }
                status = NavigationStatus.SUSPENDED;
                return;
            }
            // The crystal was placed against the current stance: the solver's
            // self-damage price assumes the body stays where it was scanned.
            // Stepping up or jumping here turns the wall shadow into an open
            // line, so freeze the inputs until the hazard pass detonates.
            if (crystalPending) {
                if (status != NavigationStatus.SUSPENDED) {
                    detail = "suspended: crystal pending";
                    trace(detail);
                }
                status = NavigationStatus.SUSPENDED;
                actuator.stopMoving();
                actuator.cancelJump();
                return;
            }
            if (status == NavigationStatus.SUSPENDED) {
                status = NavigationStatus.IDLE;
                detail = "resumed";
            }

            view.beginTick((ServerWorld) self.getEntityWorld());
            updateBlastFlee(self, state, ownAnchor);

            if (!resolveGoal(self, state, selfTeam, decision, actuator)) {
                return;
            }

            if (cooldownTicks > 0) {
                cooldownTicks--;
                status = NavigationStatus.COOLDOWN;
                detail = "cooldown " + cooldownTicks + " ticks";
                return;
            }
            if (status == NavigationStatus.COOLDOWN) {
                status = NavigationStatus.IDLE;
            }

            if (status == NavigationStatus.IDLE) {
                startSearch(startCell(self), actuator);
            }
            if (status == NavigationStatus.SEARCHING) {
                advanceSearch(self, actuator, decision, ownAnchor != null);
            }
            if (status == NavigationStatus.FOLLOWING) {
                follow(self, actuator, decision, threatAim(self, state, selfTeam), ownAnchor != null);
            }
        } catch (RuntimeException e) {
            // A navigation defect must never take down the whole server tick,
            // and it must never leave stale movement inputs behind.
            failures++;
            lastFailure = "exception: " + e;
            clearRoute();
            status = NavigationStatus.COOLDOWN;
            cooldownTicks = FAIL_COOLDOWN_TICKS;
            detail = lastFailure;
            trace(lastFailure);
            LOGGER.warn("[PrimeBot] Navigation failed for '{}'", self.getName().getString(), e);
            try {
                actuator.stopMoving();
            } catch (RuntimeException ignored) {
                // The entity may be gone; nothing else to do.
            }
        } finally {
            publishPlan();
        }
    }

    // ── Goal resolution ─────────────────────────────────────────────────

    /**
     * Refreshes the charged-anchor escape destination.
     *
     * <p>Runs before {@link #resolveGoal} so the flee goal can win over the
     * combat chase in the same tick. The anchor this bot placed itself is
     * ignored: the bot stands inside its own blast while it charges, and
     * running away there would abort its own combo.
     */
    private void updateBlastFlee(ServerPlayerEntity self, WorldState state, BlockPos ownAnchor) {
        if (blastLatch > 0) {
            blastLatch--;
        }

        if (state != null) {
            Vec3d own = ownAnchor == null ? null : Vec3d.ofCenter(ownAnchor);
            HazardObservation nearest = null;
            for (HazardObservation hazard : state.hazards()) {
                if (hazard.type() != HazardObservation.HazardType.RESPAWN_ANCHOR_CHARGED) continue;
                if (own != null && own.squaredDistanceTo(hazard.pos()) < 0.01) continue;
                if (hazard.distance() > BLAST_FLEE_TRIGGER) continue;
                if (nearest == null || hazard.distance() < nearest.distance()) {
                    nearest = hazard;
                }
            }
            if (nearest != null) {
                if (blastAnchor == null) {
                    trace("blast flee from anchor at " + nearest.pos());
                }
                blastAnchor = nearest.pos();
                blastLatch = BLAST_FLEE_LATCH_TICKS;
            }
        }

        if (blastAnchor == null || blastLatch <= 0) {
            blastAnchor = null;
            fleeGoal = null;
            return;
        }

        Vec3d feet = self.getPos();
        double dx = feet.x - blastAnchor.x;
        double dz = feet.z - blastAnchor.z;
        if (dx * dx + dz * dz >= BLAST_FLEE_DESTINATION * BLAST_FLEE_DESTINATION) {
            blastAnchor = null;
            blastLatch = 0;
            fleeGoal = null;
            return;
        }

        BlastFleeSolver.FleePlan plan = blastFleeSolver.solve(new BlastFleeSolver.FleeFacts(
                feet.x, feet.y, feet.z,
                blastAnchor.x, blastAnchor.y, blastAnchor.z,
                BLAST_FLEE_DESTINATION));
        fleeGoal = plan.flee()
                ? NavCell.containing(plan.x(), feet.y, plan.z())
                : null;
    }

    /**
     * Resolves this tick's destination and invalidates the route if it moved.
     *
     * @return true when a destination exists and navigation should continue
     */
    private boolean resolveGoal(ServerPlayerEntity self, WorldState state, String selfTeam,
                                DecisionSnapshot decision, PrimeBotActuator actuator) {
        NavCell next = null;
        boolean nextManual = false;
        String name = "";

        if (manualGoal != null) {
            next = snapStandable(manualGoal);
            nextManual = true;
            name = "manual";
        } else if (fleeGoal != null) {
            next = snapStandable(fleeGoal);
            name = "blast flee";
        } else if (decision != null && !decision.isEmpty()
                && decision.winner() == GoalType.SUSTAIN
                && state != null) {
            // Nothing else writes movement while the bot eats, so a bite at
            // sword range is free damage. Open the plan's standoff first; the
            // away-from-threat geometry is the same one the blast flee uses.
            PlayerObservation observation = GoalContextFactory.selectHostileTarget(state, selfTeam);
            if (observation != null) {
                Entity target = self.getEntityWorld().getEntityById(observation.entityId());
                Vec3d targetPos = target != null && !target.isRemoved() && target.isAlive()
                        ? target.getPos()
                        : observation.base().pos();
                Vec3d feet = self.getPos();
                double desired = decision.plan().desiredRange();
                double current = feet.distanceTo(targetPos);
                if (desired > 0.0 && current < desired) {
                    double standoff = BlastFleeSolver.retreatDistance(
                            desired, current, SUSTAIN_RETREAT_STEP);
                    BlastFleeSolver.FleePlan plan = blastFleeSolver.solve(
                            new BlastFleeSolver.FleeFacts(feet.x, feet.y, feet.z,
                                    targetPos.x, targetPos.y, targetPos.z, standoff));
                    if (plan.flee()) {
                        next = snapStandable(NavCell.containing(plan.x(), feet.y, plan.z()));
                        name = "sustain retreat";
                    }
                }
            }
        } else if (decision != null && !decision.isEmpty()
                && (decision.winner() == GoalType.MELEE_ENGAGE
                    || decision.winner() == GoalType.SHIELD_BREAK
                    || decision.winner() == GoalType.PURSUIT
                    || decision.winner() == GoalType.EXPLOSIVE_ASSAULT)
                && state != null) {
            PlayerObservation observation = GoalContextFactory.selectHostileTarget(state, selfTeam);
            if (observation != null) {
                Entity target = self.getEntityWorld().getEntityById(observation.entityId());
                Vec3d targetPos = target != null && !target.isRemoved() && target.isAlive()
                        ? target.getPos()
                        : observation.base().pos();
                double distance = self.getEyePos().distanceTo(targetPos);

                // Handoff belongs to the goals that actually swing. PURSUIT
                // keeps walking into the target: its score is already zero at
                // swing range, so holding still here would only lose a tick
                // when hysteresis is still fading the chase out.
                boolean meleeWinner = !backoffAllowed(decision);
                if (meleeWinner && distance <= HANDOFF_RANGE) {
                    // Melee already wrote this tick's inputs; do not erase them.
                    clearRoute();
                    detail = "handoff to melee at " + String.format("%.2f", distance);
                    return false;
                }
                if (decision.winner() == GoalType.EXPLOSIVE_ASSAULT
                        && distance <= HANDOFF_RANGE) {
                    clearRoute();
                    if (!actuator.getActionQueue().isEmpty()) {
                        // The hazard controller places but never writes movement,
                        // so the stop is this pass's job: without it the bot
                        // walks through the block it is about to click.
                        actuator.stopMoving();
                        detail = "handoff to hazard at " + String.format("%.2f", distance);
                    } else {
                        // Nothing queued: melee owns spacing this tick.
                        detail = "explosive assault, hazard idle at " + String.format("%.2f", distance);
                    }
                    return false;
                }

                next = snapStandable(NavCell.containing(targetPos.x, targetPos.y, targetPos.z));
                name = observation.username();
            }
        }

        if (next == null) {
            boolean wasFollowing = status == NavigationStatus.FOLLOWING;
            clearRoute();
            if (wasFollowing) {
                actuator.stopMoving();
            }
            status = NavigationStatus.IDLE;
            detail = "no target";
            return false;
        }

        boolean moved = goal == null || goal.distanceTo(next) > GOAL_MOVE_DISTANCE;
        boolean ownershipChanged = manual != nextManual;
        boolean hadRoute = status == NavigationStatus.SEARCHING
                || status == NavigationStatus.FOLLOWING;
        goal = next;
        manual = nextManual;
        targetName = name;

        if (moved || ownershipChanged) {
            if (hadRoute) {
                replans++;
            }
            clearRoute();
            detail = "goal " + next + (name.isEmpty() ? "" : " (" + name + ")");
            trace(detail);
        }
        return true;
    }

    // ── Search ──────────────────────────────────────────────────────────

    private void startSearch(NavCell start, PrimeBotActuator actuator) {
        // A player added to the world keeps its chunk unregistered for a tick
        // or two. Treating that as a failed search used to cost the whole
        // FAIL_COOLDOWN_TICKS, which is a 1.5-second freeze at the start of a
        // chase; waiting one tick costs nothing and the next attempt sees the
        // real terrain.
        if (view.kind(start.x(), start.y(), start.z()) == NavigationWorld.UNKNOWN) {
            status = NavigationStatus.IDLE;
            detail = "waiting for chunk load at " + start;
            return;
        }
        subGoal = guide.nextSubGoal(start, goal,
                config.horizontalRadius(), config.verticalRadius());
        subGoal = snapStandable(subGoal);
        // The target's chunk has the same registration delay as the bot's.
        // Searching while the sub-goal sits in an unloaded chunk exhausts the
        // open set at the border and spends the failure cooldown there.
        if (!view.isLoaded(subGoal.x(), subGoal.z())) {
            status = NavigationStatus.IDLE;
            detail = "waiting for goal chunk at " + subGoal;
            return;
        }
        solver.reset(start, subGoal);
        searchStart = start;
        searchTicks = 0;
        path = List.of();
        waypointIndex = 0;
        jumpCooldown = 0;
        status = NavigationStatus.SEARCHING;
        searches++;
        progressTicks = 0;
        if (manual) {
            // A manual route is an explicit command: stand still while the
            // planner works. A combat chase keeps walking in advanceSearch.
            actuator.stopMoving();
        }
        trace("search " + start + " -> " + subGoal
                + " (goal " + goal + ", budget " + config.nodeBudget() + ")");
    }

    /**
     * Keeps a combat chase walking while the planner works.
     *
     * <p>Melee writes its own spacing for {@code MELEE_ENGAGE} and
     * {@code SHIELD_BREAK}, but {@code PURSUIT} is a walk-in goal and melee
     * stands down for it. The search phase used to rely on melee's intent, so
     * every replan against a moving target froze the body for the length of
     * the search. That is the measured stall behind the pursuit test: five
     * still ticks inside one {@code PURSUIT} window.
     */
    private void keepChaseMoving(ServerPlayerEntity self, PrimeBotActuator actuator,
                                 DecisionSnapshot decision, boolean anchorPlaced) {
        // Only PURSUIT needs this. Melee handles every other navigation goal
        // and may deliberately write a zero forward at its spacing range;
        // treating that as "nobody moved" would walk the bot off its stance.
        if (decision == null || decision.winner() != GoalType.PURSUIT) {
            return;
        }
        MovementIntent intent = actuator.getMovementIntent();
        if (intent.forward() != 0.0f || intent.strafe() != 0.0f) {
            // Should not happen for PURSUIT, but never fight a movement writer.
            return;
        }
        Vec3d feet = self.getPos();
        boolean longRun = !anchorPlaced && goal != null
                && ChasePace.sprint(decision.winner(), horizontalSquared(feet, goal));
        // The route is still being searched, so the next sub-goal cell is the
        // only honest heading available.
        actuator.lookAt(self.getEyePos(),
                new Vec3d(subGoal.centerX(), self.getEyePos().y, subGoal.centerZ()));
        actuator.move(1.0f, 0.0f);
        actuator.setSprinting(longRun);
    }

    private void advanceSearch(ServerPlayerEntity self, PrimeBotActuator actuator,
                               DecisionSnapshot decision, boolean anchorPlaced) {
        if (manual) {
            actuator.stopMoving();
        } else {
            keepChaseMoving(self, actuator, decision, anchorPlaced);
        }
        if (++searchTicks > SEARCH_TICK_LIMIT) {
            fail("search deadline after " + SEARCH_TICK_LIMIT + " ticks at " + searchStart);
            return;
        }

        long begin = System.nanoTime();
        NavigationSearchResult result = solver.advance(view, config.nodeBudget());
        recordSearchTiming(System.nanoTime() - begin);

        switch (result.status()) {
            case SUCCESS -> {
                path = result.path();
                partialRoute = result.partial();
                waypointIndex = 0;
                jumpCooldown = 0;
                progressAnchor = self.getPos();
                progressTicks = 0;
                status = NavigationStatus.FOLLOWING;
                detail = partialRoute
                        ? "partial path " + path.size() + " waypoints"
                        : "path " + path.size() + " waypoints";
                trace("search ok: " + result.detail() + ", "
                        + result.totalExpanded() + " nodes, "
                        + String.format("%.3f", lastSearchNanos / 1_000_000.0) + " ms");
            }
            case FAILED -> fail(result.detail());
            case RUNNING -> {
                status = NavigationStatus.SEARCHING;
                detail = "searching " + result.totalExpanded()
                        + "/" + config.maxExpansions() + " nodes";
            }
        }
    }

    private void fail(String reason) {
        failures++;
        lastFailure = reason == null ? "unknown" : reason;
        clearRoute();
        // The counter must restart with the new route. Leaving it above the
        // failure threshold turned every later window into an instant fail and
        // made the four-window ladder a one-shot rejection for the whole life.
        stuckWindows = 0;
        status = NavigationStatus.COOLDOWN;
        cooldownTicks = FAIL_COOLDOWN_TICKS;
        detail = "failed: " + lastFailure;
        trace(detail);
    }

    // ── Follow loop ─────────────────────────────────────────────────────

    private void follow(ServerPlayerEntity self, PrimeBotActuator actuator,
                        DecisionSnapshot decision, Vec3d threatAim, boolean anchorPlaced) {
        navigatedTicks++;
        if (jumpCooldown > 0) jumpCooldown--;
        Vec3d feet = self.getPos();

        int advanced = 0;
        while (waypointIndex < path.size()
                && advanced++ < 16
                && waypointReached(self, path.get(waypointIndex))) {
            waypointIndex++;
            waypoints++;
            jumpCooldown = 0;
        }

        if (waypointIndex >= path.size()) {
            finishPath(self, actuator);
            return;
        }

        // Never skip a jump, step, drop or climb: their takeoff cell carries
        // the timing information the controller needs.
        if (waypointIndex + 1 < path.size()) {
            NavigationStep active = path.get(waypointIndex);
            NavigationStep next = path.get(waypointIndex + 1);
            if (active.move().smoothable() && next.move().smoothable()
                    && horizontalSquared(feet, next.to()) * 4.0
                        < horizontalSquared(feet, active.to())
                    && Math.abs(feet.y - next.to().y()) <= 1.0) {
                waypointIndex++;
                waypoints++;
            }
        }

        NavigationStep step = path.get(waypointIndex);
        boolean inWater = self.isTouchingWater();
        boolean dive = diveStep(step, inWater);
        boolean onClimbable = NavigationWorld.climbable(
                view.kind(self.getBlockX(), self.getBlockY(), self.getBlockZ()));

        if (backoffTicks > 0 && backoffAllowed(decision)) {
            // Window 1 backs off instead of jumping in place: a bot pressed
            // against a ledge needs a run-up, and retreating also breaks the
            // collision that pinned it. The watchdog is skipped on purpose so
            // the retreat itself is not counted as another stuck window.
            backoffTicks--;
            Vec3d retreat = new Vec3d(step.to().centerX(), self.getEyePos().y, step.to().centerZ());
            actuator.lookAt(self.getEyePos(), retreat);
            actuator.setSprinting(false);
            actuator.move(-1.0f, 0.0f);
            detail = "backoff " + backoffTicks;
            return;
        }

        if (stuckWatchdog(self, inWater, onClimbable, step, decision)) {
            actuator.stopMoving();
            return;
        }

        if (step.move() == NavMove.CLIMB) {
            Vec3d climbAim = new Vec3d(step.to().centerX(), self.getEyePos().y, step.to().centerZ());
            actuator.lookAt(self.getEyePos(), climbAim);
            actuator.move(0.0f, 0.0f);
            actuator.setSprinting(false);
            if (step.dy() > 0) {
                actuator.requestJump();
                jumps++;
            }
            return;
        }

        boolean onGround = self.isOnGround();
        // The old gate measured this one-block waypoint, so it was false for
        // every walk step and the chase never got out of a walk. What is left
        // of the route decides the pace. A live anchor of ours is the exception:
        // the blast price was scanned at the current stance, and hopping toward
        // the target is how the bot pays more than it needs to.
        boolean longRun = !anchorPlaced
                && goal != null
                && ChasePace.sprint(decision == null ? null : decision.winner(),
                        horizontalSquared(feet, goal));
        NavMove nextMove = waypointIndex + 1 < path.size()
                ? path.get(waypointIndex + 1).move()
                : null;
        Vec3d aim = new Vec3d(step.to().centerX(), self.getEyePos().y, step.to().centerZ());
        if (dive) {
            // Vanilla steers swim velocity.y toward the look vector. A level
            // gaze at the waypoint leaves the bot bobbing at the surface.
            aim = new Vec3d(step.to().centerX(), step.to().y() + 0.5, step.to().centerZ());
        }
        double takeoffDistance = step.requiresJump()
                ? horizontalSquared(feet, step.from())
                : Double.MAX_VALUE;
        boolean onTakeoff = takeoffDistance <= JUMP_TAKEOFF_RADIUS * JUMP_TAKEOFF_RADIUS;

        if (step.requiresJump() && !inWater && !onTakeoff) {
            // Get onto the takeoff cell before spending the jump.
            aim = new Vec3d(step.from().centerX(), self.getEyePos().y, step.from().centerZ());
        }

        if (keepFacingDuringRetreat(self, actuator, step, feet, aim, threatAim,
                inWater, dive)) {
            return;
        }
        backpedaling = false;

        actuator.lookAt(self.getEyePos(), aim);
        actuator.move(1.0f, 0.0f);

        if (step.requiresJump() && !inWater && onGround && onTakeoff
                && jumpCooldown == 0 && actuator.getRotation().isAtTarget(25.0f)) {
            // Jump only once the smoothed yaw actually faces the ledge. A jump
            // spent while still turning travels in the old direction and lands
            // on the takeoff cell again; the cooldown then retries the arc
            // instead of leaving the bot pressed against the step forever.
            actuator.requestJump();
            jumpCooldown = JUMP_RETRY_TICKS;
            jumps++;
            trace("jump " + step.move() + " " + step.from() + " -> " + step.to());
        }

        if (longRun
                && ChasePace.hop(step.move(), nextMove, onGround, inWater, dive, jumpCooldown)
                && actuator.getRotation().isAtTarget(25.0f)) {
            // The steps above are the planner's jumps. This is the bunny hop a
            // player does on flat ground: it covers more per tick than a sprint
            // and it is what the recorded chases spend most of their airtime on.
            // No retry cooldown here: the ground check is the only gate a
            // player has, and sharing the step-up cooldown would stall a
            // ledge met within a hop of the previous landing.
            actuator.requestJump();
            jumps++;
        }

        if (dive) {
            actuator.requestDescend();
            // Sink first: sprinting cancels fluid gravity, and vanilla only
            // enters the swim pose once the eyes are under the surface.
            actuator.setSprinting(self.isSwimming() || self.isSubmergedInWater());
        } else if (inWater) {
            actuator.setSprinting(false);
            swimPulse++;
            if ((swimPulse & 1) == 0) {
                actuator.requestJump();
                jumps++;
            }
        } else {
            // The last term is the legacy catch-up sprint: after a hit pushes
            // the body off its next waypoint it still needs the run-up back.
            // The pace above is additive on purpose; replacing this gate is
            // what changed every duel's knockback recovery.
            boolean sprint = step.move() == NavMove.JUMP_GAP
                    || step.move() == NavMove.STEP_UP
                    || longRun
                    || horizontalSquared(feet, step.to())
                        > SPRINT_REMAINING * SPRINT_REMAINING;
            actuator.setSprinting(sprint);
        }
    }

    /**
     * Writes a backpedal or a strafe instead of turning the body away.
     *
     * <p>Only the routes whose whole purpose is opening a gap against a tracked
     * enemy qualify: the sustain standoff and the charged-anchor flee. Every
     * other route keeps the plain look-and-walk path, and so does a step that
     * needs a jump, because a step-up has to be faced to be climbed.
     *
     * <p>The measured defect this closes: the sustain retreat used to turn 180
     * degrees away from the target and walk (33 retreat ticks, mean 78 degree
     * yaw error, worst 180), so every tick of the retreat was unswingable even
     * with a fully charged sword.
     *
     * <p>Melee usually owns the aim, but it deliberately stands down on ticks
     * where the hazard pass queued actions - exactly the ticks a charged-anchor
     * flee runs on. So the gaze is checked, and repaired here when it is stale:
     * a backpedal that keeps a heading nobody aimed is not the tactic this
     * exists for. The repair only fires past {@link #MAX_GAZE_ERROR}, so a
     * humanized profile's own aim jitter survives the normal case.
     *
     * @return true when the inputs were written and the caller must not aim
     */
    private boolean keepFacingDuringRetreat(ServerPlayerEntity self,
                                            PrimeBotActuator actuator,
                                            NavigationStep step,
                                            Vec3d feet,
                                            Vec3d aim,
                                            Vec3d threatAim,
                                            boolean inWater,
                                            boolean dive) {
        // Water keeps its own handling: the swim-up pulse is vanilla's only
        // way out of the surface, and a dive needs the descend flag. Returning
        // early here would drop both and leave the bot bobbing or sinking.
        if (threatAim == null || step.requiresJump() || inWater || dive
                || !isCombatRetreat()) {
            return false;
        }
        if (gazeErrorDegrees(self, actuator, threatAim) > MAX_GAZE_ERROR) {
            // Nobody re-aimed this tick and the heading is not the enemy's:
            // put it back before calling the move a backpedal.
            actuator.snapLookAt(self.getEyePos(), threatAim);
        }
        RetreatFacingSolver.FacingPlan facing = RetreatFacingSolver.solve(
                actuator.getRotation().getYaw(), aim.x - feet.x, aim.z - feet.z, backpedaling);
        if (!facing.keepFacing()) {
            return false;
        }
        backpedaling = true;
        // Sprinting backwards is not a vanilla input people use, and the point
        // of the move is the gap, not the speed.
        actuator.setSprinting(false);
        // A jump queued by another pass would fire under a backpedal and break
        // the eye line the whole move exists to keep.
        actuator.cancelJump();
        actuator.move(facing.forward(), facing.strafe());
        detail = "backpedal " + targetName;
        return true;
    }

    /** Angle between the body's gaze and the tracked enemy, in degrees. */
    private static double gazeErrorDegrees(ServerPlayerEntity self,
                                           PrimeBotActuator actuator,
                                           Vec3d threatAim) {
        Vec3d toThreat = threatAim.subtract(self.getEyePos());
        if (toThreat.lengthSquared() < 1.0e-8) return 0.0;
        double yaw = Math.toRadians(actuator.getRotation().getYaw());
        double dot = (-Math.sin(yaw)) * toThreat.x + Math.cos(yaw) * toThreat.z;
        double flat = Math.hypot(toThreat.x, toThreat.z);
        if (flat < 1.0e-8) return 0.0;
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot / flat))));
    }

    /** The two destinations that are a disengage rather than a walk. */
    private boolean isCombatRetreat() {
        return "sustain retreat".equals(targetName) || "blast flee".equals(targetName);
    }

    /** Body centre of the tracked hostile, or null when nobody is tracked. */
    private static Vec3d threatAim(ServerPlayerEntity self, WorldState state, String selfTeam) {
        if (state == null) return null;
        PlayerObservation observation = GoalContextFactory.selectHostileTarget(state, selfTeam);
        if (observation == null) return null;
        Entity target = self.getEntityWorld().getEntityById(observation.entityId());
        if (target != null && !target.isRemoved() && target.isAlive()) {
            return target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
        }
        return observation.base().pos();
    }

    /**
     * True when the active step is a deliberate swim down through water.
     *
     * <p>The vertical move is only a signal; the dive itself needs the
     * downward aim and the cleared jump flag in {@link #follow}.
     */
    static boolean diveStep(NavigationStep step, boolean inWater) {
        return inWater && step.move() == NavMove.SWIM && step.dy() < 0;
    }

    /**
     * The anti-stuck retreat writes a -1.0 forward input. Melee runs earlier
     * in the tick, so that write would erase its spacing input mid-combat.
     */
    static boolean backoffAllowed(DecisionSnapshot decision) {
        return decision == null || decision.isEmpty()
                || (decision.winner() != GoalType.MELEE_ENGAGE
                    && decision.winner() != GoalType.SHIELD_BREAK);
    }

    private void finishPath(ServerPlayerEntity self, PrimeBotActuator actuator) {
        // Only real arrival ends a route. A sub-goal within a block of the
        // goal used to count as success here, which released a dive one block
        // above a submerged goal; the idle float then pulled the bot back to
        // the surface before the next tick could correct it.
        boolean arrived = goal != null && goalReached(self, goal);

        path = List.of();
        waypointIndex = 0;
        jumpCooldown = 0;
        backoffTicks = 0;
        status = NavigationStatus.IDLE;
        stuckWindows = 0;
        progressTicks = 0;
        actuator.stopMoving();

        if (arrived) {
            reached++;
            detail = "reached " + goal;
            trace(detail);
            if (manual) {
                manualGoal = null;
                manual = false;
            }
            goal = null;
            subGoal = null;
        } else {
            detail = "sub-goal reached, chaining sector";
            trace(detail + " at " + searchStart);
        }
    }

    /**
     * Samples horizontal progress every {@link #STUCK_WINDOW_TICKS} ticks.
     *
     * @return true when the route was dropped or failed this tick
     */
    private boolean stuckWatchdog(ServerPlayerEntity self,
                                  boolean inWater, boolean climbing, NavigationStep step,
                                  DecisionSnapshot decision) {
        progressTicks++;
        if (progressTicks < STUCK_WINDOW_TICKS) return false;

        double moved = Math.hypot(self.getX() - progressAnchor.x,
                self.getZ() - progressAnchor.z);
        progressAnchor = self.getPos();
        progressTicks = 0;

        if (moved >= STUCK_PROGRESS || inWater || climbing) {
            stuckWindows = 0;
            return false;
        }

        stuckWindows++;
        if (stuckWindows == 1) {
            if (backoffAllowed(decision)) {
                backoffTicks = BACKOFF_TICKS;
                detail = "stuck window 1: back off for run-up";
                trace(detail + " at " + NavCell.containing(self.getX(), self.getY(), self.getZ()));
            }
            return false;
        }
        if (stuckWindows == 2) {
            stucks++;
            backoffTicks = 0;
            detail = "stuck window 2: replan";
            trace(detail + " at waypoint " + step.to());
            clearRoute();
            status = NavigationStatus.IDLE;
            return true;
        }
        if (stuckWindows >= 4) {
            stucks++;
            fail("stuck for " + stuckWindows + " windows near "
                    + NavCell.containing(self.getX(), self.getY(), self.getZ()));
            return true;
        }
        return false;
    }

    private boolean waypointReached(ServerPlayerEntity self, NavigationStep step) {
        double vertical = step.move() == NavMove.SWIM ? SWIM_VERTICAL : WAYPOINT_VERTICAL;
        return horizontalSquared(self.getPos(), step.to())
                    <= WAYPOINT_RADIUS * WAYPOINT_RADIUS
                && Math.abs(self.getY() - step.to().y()) <= vertical;
    }

    private boolean goalReached(ServerPlayerEntity self, NavCell cell) {
        return horizontalSquared(self.getPos(), cell) <= GOAL_RADIUS * GOAL_RADIUS
                && Math.abs(self.getY() - cell.y()) <= 1.0;
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private NavCell startCell(ServerPlayerEntity self) {
        NavCell cell = NavCell.containing(self.getX(), self.getY() + 0.001, self.getZ());
        if (view.kind(cell.x(), cell.y(), cell.z()) == NavigationWorld.SOLID) {
            NavCell up = cell.offset(0, 1, 0);
            if (NavigationWorld.passable(view.kind(up.x(), up.y(), up.z()))) {
                return up;
            }
        }
        return cell;
    }

    /**
     * Moves a goal onto a standable cell. The vertical column is tried first,
     * then a small horizontal ring, because a sector projection can land
     * inside a wall or on a roof. Bounded on purpose: this runs on the server
     * thread and must never turn into a region scan.
     */
    private NavCell snapStandable(NavCell cell) {
        if (view.isStandable(cell.x(), cell.y(), cell.z())) return cell;
        for (int dy = 1; dy <= 2; dy++) {
            NavCell up = cell.offset(0, dy, 0);
            if (view.isStandable(up.x(), up.y(), up.z())) return up;
            NavCell down = cell.offset(0, -dy, 0);
            if (view.isStandable(down.x(), down.y(), down.z())) return down;
        }
        for (int radius = 1; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = 0; dy >= -2; dy--) {
                        NavCell candidate = cell.offset(dx, dy, dz);
                        if (view.isStandable(candidate.x(), candidate.y(), candidate.z())) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return cell;
    }

    private static double horizontalSquared(Vec3d position, NavCell cell) {
        double dx = position.x - cell.centerX();
        double dz = position.z - cell.centerZ();
        return dx * dx + dz * dz;
    }

    private void clearRoute() {
        path = List.of();
        partialRoute = false;
        waypointIndex = 0;
        jumpCooldown = 0;
        backoffTicks = 0;
        backpedaling = false;
        subGoal = null;
        searchStart = null;
        searchTicks = 0;
        if (status != NavigationStatus.SUSPENDED && status != NavigationStatus.COOLDOWN) {
            status = NavigationStatus.IDLE;
        }
    }

    private void recordSearchTiming(long nanos) {
        long value = Math.max(0L, nanos);
        lastSearchNanos = value;
        totalSearchNanos += value;
        searchSamples++;
        if (value > peakSearchNanos) peakSearchNanos = value;
    }

    private void publishPlan() {
        NavMove nextMove = waypointIndex < path.size() ? path.get(waypointIndex).move() : null;
        lastPlan = new NavigationPlan(status, searchStart, goal, subGoal, path,
                waypointIndex, nextMove, manual, targetName, detail);
    }

    private void trace(String line) {
        trace.addLast("t" + ticks + " " + line);
        while (trace.size() > TRACE_LIMIT) {
            trace.removeFirst();
        }
    }

    // ── Diagnostics ─────────────────────────────────────────────────────

    public NavigationPlan getPlan() {
        return lastPlan;
    }

    public NavigationStatus getStatus() {
        return status;
    }

    public String getDetail() {
        return detail;
    }

    public String getTargetName() {
        return targetName;
    }

    public NavCell getGoal() {
        return goal;
    }

    public NavCell getSubGoal() {
        return subGoal;
    }

    public boolean isManual() {
        return manual;
    }

    public boolean isNavigating() {
        return status == NavigationStatus.SEARCHING || status == NavigationStatus.FOLLOWING;
    }

    public NavigationConfig getConfig() {
        return config;
    }

    public long getTicks() { return ticks; }
    public long getNavigatedTicks() { return navigatedTicks; }
    public long getSearches() { return searches; }
    public long getReplans() { return replans; }
    public long getJumps() { return jumps; }
    public long getStucks() { return stucks; }
    public long getWaypointsPassed() { return waypoints; }
    public long getReachedGoals() { return reached; }
    public long getFailures() { return failures; }
    public String getLastFailure() { return lastFailure; }
    public long getLastSearchNanos() { return lastSearchNanos; }
    public long getPeakSearchNanos() { return peakSearchNanos; }
    public long getAverageSearchNanos() {
        return searchSamples == 0 ? 0L : totalSearchNanos / searchSamples;
    }

    public List<String> getTraceLines() {
        return List.copyOf(trace);
    }

    /** Drops all per-life state and diagnostics; call on destroy and respawn. */
    public void reset() {
        status = NavigationStatus.IDLE;
        manualGoal = null;
        goal = null;
        subGoal = null;
        searchStart = null;
        targetName = "";
        manual = false;
        path = List.of();
        waypointIndex = 0;
        cooldownTicks = 0;
        searchTicks = 0;
        swimPulse = 0;
        backoffTicks = 0;
        jumpCooldown = 0;
        blastAnchor = null;
        blastLatch = 0;
        fleeGoal = null;
        detail = "idle";
        progressAnchor = Vec3d.ZERO;
        progressTicks = 0;
        stuckWindows = 0;
        ticks = 0;
        navigatedTicks = 0;
        searches = 0;
        replans = 0;
        jumps = 0;
        stucks = 0;
        waypoints = 0;
        reached = 0;
        failures = 0;
        lastSearchNanos = 0;
        peakSearchNanos = 0;
        totalSearchNanos = 0;
        searchSamples = 0;
        lastFailure = "";
        lastPlan = NavigationPlan.IDLE;
        trace.clear();
        view.clear();
    }
}
