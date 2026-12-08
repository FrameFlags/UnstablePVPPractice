package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.Locale;

/**
 * Pure data emitted by the decision engine for the winning goal.
 *
 * <p>Carries the goal, the execution intent and the distance band the bot
 * wants to hold for that intent. Execution phases consume this; nothing in
 * Phase 5 acts on it.
 *
 * @param goal         winning goal; {@link GoalType#IDLE} when nothing scored
 * @param intent       execution intent for the goal
 * @param desiredRange preferred standoff distance in blocks; 0 when neutral
 */
public record ActionPlan(GoalType goal, ActionIntent intent, double desiredRange) {

    /** The neutral plan: no goal, no intent, no range. */
    public static final ActionPlan IDLE = new ActionPlan(GoalType.IDLE, ActionIntent.IDLE, 0.0);

    public ActionPlan {
        goal = goal == null ? GoalType.IDLE : goal;
        intent = intent == null ? ActionIntent.IDLE : intent;
        desiredRange = Double.isFinite(desiredRange) && desiredRange > 0.0 ? desiredRange : 0.0;
    }

    /** True when this is the neutral idle plan. */
    public boolean isIdle() {
        return goal == GoalType.IDLE;
    }

    /** One-line human/agent readable form, e.g. {@code MELEE_ENGAGE -> MELEE_APPROACH @2.5}. */
    public String describe() {
        return goal.name() + " -> " + intent.name()
            + (desiredRange > 0.0 ? String.format(Locale.ROOT, " @%.1f", desiredRange) : "");
    }
}
