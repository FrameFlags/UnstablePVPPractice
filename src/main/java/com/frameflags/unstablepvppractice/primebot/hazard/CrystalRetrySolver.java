package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Decides whether a crystal placement that produced no entity is retried.
 *
 * <p>At most one retry is allowed: a pending crystal suspends navigation by
 * design, so bounding the retry to one keeps the pending window at five ticks
 * instead of the 100-tick timeout.
 */
public final class CrystalRetrySolver {

    public static final int RETRY_LIMIT = 1;

    public enum Action { RETRY, WAIT, CLEAR }

    public record Decision(Action action, int nextAttempts) {}

    private CrystalRetrySolver() {
    }

    public static Decision decide(int attemptsSoFar, boolean baseClear, boolean baseInReach, int cooldownTicks) {
        if (attemptsSoFar >= RETRY_LIMIT || !baseClear || !baseInReach) {
            return new Decision(Action.CLEAR, attemptsSoFar);
        }
        if (cooldownTicks > 0) {
            return new Decision(Action.WAIT, attemptsSoFar);
        }
        return new Decision(Action.RETRY, attemptsSoFar + 1);
    }
}
