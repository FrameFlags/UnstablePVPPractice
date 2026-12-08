package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.Objects;

/**
 * First line of a recording file.
 *
 * <p>{@code seed} is -1 when the session did not know one. The duel harness
 * writes its seed to {@code logs/primebot-traces/duels.jsonl}; this header is
 * deliberately not coupled to the duel runner.
 *
 * <p>Version 2 adds the observation fields a policy needs to imitate potions,
 * totems, shields and crit timing. Version 3 adds engine state (hand swing,
 * elytra glide, opponent hurt window) and per-tick damage events so a player
 * driven by direct method calls, such as a VexBot, is still captured. Older
 * rows carry none of it, so the reader refuses them instead of decoding a
 * state that never happened.
 */
public record RecordingHeader(
        int version,
        String label,
        int tickRate,
        String startedAt,
        boolean includeBots,
        long seed) {

    public static final int CURRENT_VERSION = 3;

    public RecordingHeader {
        if (version <= 0) {
            throw new IllegalArgumentException("version must be positive, got " + version);
        }
        if (tickRate <= 0) {
            throw new IllegalArgumentException("tickRate must be positive, got " + tickRate);
        }
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(startedAt, "startedAt");
    }
}
