package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure batch schedule and aggregation for duel measurement.
 *
 * <p>A batch of {@code n} seeds produces {@code 2n} plans: each seed plays
 * once with the first profile on arena side 0 and once with it on side 1. That
 * is the smallest schedule that removes position bias from a profile
 * comparison.
 *
 * <p>This class knows nothing about Minecraft. The in-engine runner turns a
 * plan into two spawned bots and hands the observed result back.
 */
public final class DuelBatch {

    public static final int MIN_SEEDS = 1;
    public static final int MAX_SEEDS = 500;
    public static final long DEFAULT_SEED = 1000L;

    /**
     * One scheduled duel.
     *
     * @param id            stable plan id, {@code duel-<seed>-<side>}
     * @param seed          batch seed, shared by the mirrored pair
     * @param side          arena side of the first profile, 0 or 1
     * @param firstProfile  profile id for side {@code side}
     * @param secondProfile profile id for the opposite side
     * @param firstKit      kit id for the first profile
     * @param secondKit     kit id for the second profile
     */
    public record DuelPlan(String id,
                           long seed,
                           int side,
                           String firstProfile,
                           String secondProfile,
                           String firstKit,
                           String secondKit) {

        public DuelPlan {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("duel plan id must not be blank");
            }
            if (side != 0 && side != 1) {
                throw new IllegalArgumentException("duel plan side must be 0 or 1: " + side);
            }
            requireId(firstProfile, "first profile");
            requireId(secondProfile, "second profile");
            requireId(firstKit, "first kit");
            requireId(secondKit, "second kit");
        }
    }

    public record WilsonInterval(double low, double high) {
        public WilsonInterval {
            if (!Double.isFinite(low) || !Double.isFinite(high)
                    || low < 0.0 || high > 1.0 || low > high) {
                throw new IllegalArgumentException(
                        "Wilson interval must be inside [0, 1]: " + low + ".." + high);
            }
        }
    }

    /**
     * Aggregated score for one batch.
     *
     * <p>{@code winsA} and {@code winsB} are profile wins when the profiles
     * differ. In a same-profile mirror there is only one profile id, so they
     * mean first-slot and second-slot wins: the position-bias reading.
     *
     * @param total       number of duels
     * @param winsA       profile A wins, or first-slot wins in a mirror
     * @param winsB       profile B wins, or second-slot wins in a mirror
     * @param draws       duels with equal health or a mutual kill
     * @param winRateA    winsA / (winsA + winsB), 0.5 when there are no decisive duels
     * @param intervalLow Wilson 95% low bound over decisive duels
     * @param intervalHigh Wilson 95% high bound over decisive duels
     * @param eloDeltaA   summed Elo change for A, 0 in a same-profile mirror
     * @param ratingA     final A rating, 1500 in a same-profile mirror
     * @param ratingB     final B rating, 1500 in a same-profile mirror
     */
    public record DuelSummary(int total,
                              int winsA,
                              int winsB,
                              int draws,
                              double winRateA,
                              double intervalLow,
                              double intervalHigh,
                              double eloDeltaA,
                              double ratingA,
                              double ratingB) {
        public DuelSummary {
            if (total < 0 || winsA < 0 || winsB < 0 || draws < 0) {
                throw new IllegalArgumentException("duel summary counts must be >= 0");
            }
            if (winsA + winsB + draws != total) {
                throw new IllegalArgumentException(
                        "duel summary must add up: " + winsA + "+" + winsB + "+" + draws
                                + " != " + total);
            }
            if (!Double.isFinite(winRateA) || winRateA < 0.0 || winRateA > 1.0) {
                throw new IllegalArgumentException("duel win rate must be 0..1: " + winRateA);
            }
            if (!Double.isFinite(intervalLow) || !Double.isFinite(intervalHigh)
                    || intervalLow < 0.0 || intervalHigh > 1.0 || intervalLow > intervalHigh) {
                throw new IllegalArgumentException(
                        "duel interval must be inside [0, 1]: "
                                + intervalLow + ".." + intervalHigh);
            }
            if (!Double.isFinite(eloDeltaA)
                    || !Double.isFinite(ratingA) || !Double.isFinite(ratingB)) {
                throw new IllegalArgumentException("duel Elo values must be finite");
            }
        }
    }

    private DuelBatch() {
    }

    /**
     * Builds the mirrored schedule for one profile pairing.
     *
     * <p>Plan {@code -0} puts A on side 0, plan {@code -1} puts B on side 0.
     * Both plans share the batch seed; the per-bot seed is derived from the
     * seed and the arena side, so a profile keeps its rolls across the pair.
     */
    public static List<DuelPlan> mirror(String profileA,
                                        String kitA,
                                        String profileB,
                                        String kitB,
                                        int seeds,
                                        long baseSeed) {
        requireId(profileA, "profile A");
        requireId(profileB, "profile B");
        requireId(kitA, "kit A");
        requireId(kitB, "kit B");
        if (seeds < MIN_SEEDS || seeds > MAX_SEEDS) {
            throw new IllegalArgumentException(
                    "duel seeds must be " + MIN_SEEDS + ".." + MAX_SEEDS + ": " + seeds);
        }

        List<DuelPlan> plans = new ArrayList<>(seeds * 2);
        for (int i = 0; i < seeds; i++) {
            long seed = baseSeed + i;
            plans.add(new DuelPlan("duel-" + seed + "-0", seed, 0,
                    profileA, profileB, kitA, kitB));
            plans.add(new DuelPlan("duel-" + seed + "-1", seed, 1,
                    profileB, profileA, kitB, kitA));
        }
        return List.copyOf(plans);
    }

    /**
     * Per-bot combat seed. SplitMix64 keeps adjacent seeds from producing
     * correlated humanization rolls, and the side bit keeps the two bots in
     * one duel from sharing a roll sequence.
     */
    public static long sideSeed(long seed, int side) {
        if (side != 0 && side != 1) {
            throw new IllegalArgumentException("duel side must be 0 or 1: " + side);
        }
        long z = seed + 0x9E3779B97F4A7C15L * (side + 1L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * Wilson 95% score interval. Draws are excluded before this call; an empty
     * sample returns the whole unit interval rather than a fake point estimate.
     */
    public static WilsonInterval wilson(int successes, int trials) {
        if (trials < 0 || successes < 0 || successes > trials) {
            throw new IllegalArgumentException(
                    "Wilson needs 0 <= successes <= trials: " + successes + "/" + trials);
        }
        if (trials == 0) {
            return new WilsonInterval(0.0, 1.0);
        }
        double p = (double) successes / trials;
        double z = 1.96;
        double z2 = z * z;
        double denominator = 1.0 + z2 / trials;
        double center = (p + z2 / (2.0 * trials)) / denominator;
        double margin = z * Math.sqrt((p * (1.0 - p) + z2 / (4.0 * trials)) / trials)
                / denominator;
        return new WilsonInterval(clamp(center - margin), clamp(center + margin));
    }

    /**
     * Aggregates one batch. Results must use only the two profiles being
     * compared; a mixed batch is a programming error, not a score.
     */
    public static DuelSummary summarize(String profileA,
                                        String profileB,
                                        List<DuelResult> results) {
        requireId(profileA, "profile A");
        requireId(profileB, "profile B");
        Objects.requireNonNull(results, "results");

        boolean sameProfile = profileA.equals(profileB);
        int winsA = 0;
        int winsB = 0;
        int draws = 0;
        double ratingA = DuelRules.DEFAULT_RATING;
        double ratingB = DuelRules.DEFAULT_RATING;
        double eloDeltaA = 0.0;

        for (DuelResult result : results) {
            requireKnownProfile(result.firstProfile(), profileA, profileB);
            requireKnownProfile(result.secondProfile(), profileA, profileB);

            DuelRules.Winner winner = result.winner();
            if (winner == DuelRules.Winner.DRAW) {
                draws++;
            } else {
                String winnerProfile = winner == DuelRules.Winner.FIRST
                        ? result.firstProfile()
                        : result.secondProfile();
                // A same-profile mirror has one id, so the only attribution
                // left is the slot. This is the position-bias reading.
                boolean aWon = sameProfile
                        ? winner == DuelRules.Winner.FIRST
                        : profileA.equals(winnerProfile);
                if (aWon) {
                    winsA++;
                } else {
                    winsB++;
                }
            }

            if (!sameProfile) {
                double scoreA;
                if (winner == DuelRules.Winner.DRAW) {
                    scoreA = 0.5;
                } else {
                    String winnerProfile = winner == DuelRules.Winner.FIRST
                            ? result.firstProfile()
                            : result.secondProfile();
                    scoreA = profileA.equals(winnerProfile) ? 1.0 : 0.0;
                }
                double delta = DuelRules.eloDelta(ratingA, ratingB, scoreA);
                ratingA += delta;
                ratingB -= delta;
                eloDeltaA += delta;
            }
        }

        int decisive = winsA + winsB;
        double winRate = decisive == 0 ? 0.5 : (double) winsA / decisive;
        WilsonInterval interval = decisive == 0
                ? new WilsonInterval(0.0, 1.0)
                : wilson(winsA, decisive);
        return new DuelSummary(results.size(), winsA, winsB, draws, winRate,
                interval.low(), interval.high(), eloDeltaA, ratingA, ratingB);
    }

    private static void requireKnownProfile(String id, String profileA, String profileB) {
        if (!profileA.equals(id) && !profileB.equals(id)) {
            throw new IllegalArgumentException(
                    "duel result names profile '" + id + "' outside the batch");
        }
    }

    private static void requireId(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " id must not be blank");
        }
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
