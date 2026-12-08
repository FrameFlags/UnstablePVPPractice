package com.frameflags.unstablepvppractice.primebot.simulation;

import java.util.Objects;

/**
 * One finished duel, in the vocabulary the batch aggregator needs.
 *
 * <p>Profiles and kits are stored per slot because a mirrored batch swaps them
 * between plans. The winner is resolved by {@link DuelRules} at finish time and
 * kept here so a summary never has to re-derive it from health.
 *
 * @param planId        plan id from {@link DuelBatch.DuelPlan}
 * @param seed          the batch seed this plan belongs to
 * @param side          arena side of the first slot, 0 or 1
 * @param firstProfile  profile id of the first slot
 * @param secondProfile profile id of the second slot
 * @param firstKit      kit id of the first slot
 * @param secondKit     kit id of the second slot
 * @param winner        resolved winner
 * @param timedOut      true when the window expired before a death
 * @param ticks         server ticks the duel lasted, at least 1
 * @param firstHealth   first slot health at finish, 0 when dead
 * @param secondHealth  second slot health at finish, 0 when dead
 * @param firstHits     damage events landed by the first slot
 * @param secondHits    damage events landed by the second slot
 */
public record DuelResult(String planId,
                         long seed,
                         int side,
                         String firstProfile,
                         String secondProfile,
                         String firstKit,
                         String secondKit,
                         DuelRules.Winner winner,
                         boolean timedOut,
                         int ticks,
                         float firstHealth,
                         float secondHealth,
                         int firstHits,
                         int secondHits) {

    public DuelResult {
        if (planId == null || planId.isBlank()) {
            throw new IllegalArgumentException("duel plan id must not be blank");
        }
        if (side != 0 && side != 1) {
            throw new IllegalArgumentException("duel side must be 0 or 1: " + side);
        }
        requireId(firstProfile, "first profile");
        requireId(secondProfile, "second profile");
        requireId(firstKit, "first kit");
        requireId(secondKit, "second kit");
        Objects.requireNonNull(winner, "winner");
        if (ticks < 0) {
            throw new IllegalArgumentException("duel ticks must be >= 0: " + ticks);
        }
        if (!Float.isFinite(firstHealth) || !Float.isFinite(secondHealth)) {
            throw new IllegalArgumentException("duel health must be finite");
        }
        if (firstHits < 0 || secondHits < 0) {
            throw new IllegalArgumentException("duel hit counts must be >= 0");
        }
    }

    private static void requireId(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " id must not be blank");
        }
    }
}
