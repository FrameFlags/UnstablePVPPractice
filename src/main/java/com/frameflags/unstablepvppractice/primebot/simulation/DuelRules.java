package com.frameflags.unstablepvppractice.primebot.simulation;

/**
 * Pure duel outcome rules and Elo math.
 *
 * <p>The runner supplies the health it observes at the end of the window; this
 * class does not know whether a zero came from a death or from a timeout. A
 * higher health total is a win, equal health is a draw, and a dead bot cannot
 * win. That single rule covers both finish types, which is why there is no
 * separate death branch in the runner.
 */
public final class DuelRules {

    public static final int ELO_K = 16;
    public static final double DEFAULT_RATING = 1500.0;

    public enum Winner {
        FIRST,
        SECOND,
        DRAW
    }

    private DuelRules() {
    }

    /**
     * Resolves a duel from the health of the first and second slot.
     *
     * <p>Both zero is a draw, not a win for either side: a mutual kill on the
     * same tick must not invent a winner.
     */
    public static Winner resolve(float firstHealth, float secondHealth) {
        if (!Float.isFinite(firstHealth) || !Float.isFinite(secondHealth)) {
            throw new IllegalArgumentException(
                    "duel health must be finite: " + firstHealth + ", " + secondHealth);
        }
        boolean firstDead = firstHealth <= 0.0f;
        boolean secondDead = secondHealth <= 0.0f;
        if (firstDead && secondDead) {
            return Winner.DRAW;
        }
        if (firstDead) {
            return Winner.SECOND;
        }
        if (secondDead) {
            return Winner.FIRST;
        }
        if (firstHealth > secondHealth) {
            return Winner.FIRST;
        }
        if (secondHealth > firstHealth) {
            return Winner.SECOND;
        }
        return Winner.DRAW;
    }

    /** Standard logistic Elo expectation for the first slot. */
    public static double expectedScore(double firstRating, double secondRating) {
        return 1.0 / (1.0 + Math.pow(10.0, (secondRating - firstRating) / 400.0));
    }

    /**
     * Elo delta for the first slot. A draw scores half a point.
     */
    public static double eloDelta(double firstRating, double secondRating, double firstScore) {
        if (!Double.isFinite(firstRating) || !Double.isFinite(secondRating)) {
            throw new IllegalArgumentException("Elo ratings must be finite");
        }
        if (!Double.isFinite(firstScore) || firstScore < 0.0 || firstScore > 1.0) {
            throw new IllegalArgumentException("Elo score must be 0..1: " + firstScore);
        }
        return ELO_K * (firstScore - expectedScore(firstRating, secondRating));
    }
}
