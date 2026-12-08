package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * Maps the winning goal to an execution intent and standoff range.
 *
 * <p>Deliberately a table, not a decision: the thinking already happened in
 * the utility scores. This class only answers "given this goal, what is the
 * bot trying to do and how far from the target does it want to be".
 *
 * <p>Ranges encode doctrine from the extracted PvP logic:
 * <ul>
 *   <li>melee trades at ~2.5 blocks (inside sword reach with margin)</li>
 *   <li>shield break hugs closer (~3.0) to stay inside axe swing timing</li>
 *   <li>sustain keeps an ~8 block bubble so eating can continue under pursuit
 *       (execution turns this into disengage-then-eat)</li>
 *   <li>ranged holds ~12 blocks, mid-band for bow arcs</li>
 *   <li>mace setup starts around 8 blocks horizontally, then vertical</li>
 *   <li>explosives want to plant at ~4 blocks and detonate inside the blast</li>
 * </ul>
 */
public final class ActionPlanner {

    private ActionPlanner() {}

    /** Furthest a hostile can be and still be worth a 5 HP escape pearl. */
    public static final double MAX_ESCAPE_THREAT_RANGE = 10.0;

    /**
     * @param goal    winner from {@link GoalSelector}
     * @param context context the goal was scored against
     * @return the plan for this tick
     */
    public static ActionPlan plan(GoalType goal, GoalContext context) {
        if (goal == null) return ActionPlan.IDLE;
        return switch (goal) {
            case IDLE -> ActionPlan.IDLE;
            case EMERGENCY_SURVIVAL -> new ActionPlan(goal, emergencyIntent(context), 0.0);
            case SUSTAIN -> new ActionPlan(goal, ActionIntent.CONSUME, 8.0);
            case MELEE_ENGAGE -> new ActionPlan(goal, ActionIntent.MELEE_APPROACH, 2.5);
            case PURSUIT -> new ActionPlan(goal, ActionIntent.MELEE_APPROACH, 2.5);
            case SHIELD_BREAK -> new ActionPlan(goal, ActionIntent.SHIELD_BREAK, 3.0);
            case RANGED_SUPPRESSION -> new ActionPlan(goal, ActionIntent.RANGED_POSITION, 12.0);
            case MACE_DIVE -> new ActionPlan(goal, ActionIntent.MACE_SETUP, 8.0);
            case EXPLOSIVE_ASSAULT -> new ActionPlan(goal, ActionIntent.EXPLOSIVE_SETUP, 4.0);
            case LOOT_ECONOMY -> new ActionPlan(goal, ActionIntent.LOOT, 0.0);
        };
    }

    /**
     * Clutch for physical danger when a clutch item exists; pearl escape
     * otherwise. A pearl is chosen when a hostile is within
     * {@link #MAX_ESCAPE_THREAT_RANGE}, or under physical danger while a
     * hostile is visible. With no visible target the plan stays on CLUTCH,
     * because tickEscape cannot throw without a threat.
     */
    private static ActionIntent emergencyIntent(GoalContext context) {
        if (context == null) return ActionIntent.CLUTCH;
        GoalContext.SelfFacts self = context.self();
        GoalContext.KitFacts kit = context.kit();
        boolean physicalDanger = self.inLava() || self.onFire() || self.fallDistance() > 3.0;
        if (kit.hasClutch() && physicalDanger) return ActionIntent.CLUTCH;
        boolean escapeFromDanger = physicalDanger && context.hasTarget();
        GoalContext.TargetFacts target = context.target();
        boolean threatClose = target != null && target.distance() <= MAX_ESCAPE_THREAT_RANGE;
        if (kit.hasTeleport() && (escapeFromDanger || threatClose)) return ActionIntent.ESCAPE_TELEPORT;
        return ActionIntent.CLUTCH;
    }
}
