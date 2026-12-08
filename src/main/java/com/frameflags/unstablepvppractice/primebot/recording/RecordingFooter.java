package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.Objects;

/**
 * Last line of a recording file.
 *
 * <p>{@code actionChecksum} is the FNV-1a 64 hash of the live action stream.
 * The reader recomputes it from the decoded samples; a mismatch means the
 * file no longer describes the run that produced it.
 */
public record RecordingFooter(
        int samples,
        int ticks,
        long actionChecksum,
        String stoppedAt,
        String reason) {

    public RecordingFooter {
        if (samples < 0) {
            throw new IllegalArgumentException("samples must be non-negative, got " + samples);
        }
        if (ticks < 0) {
            throw new IllegalArgumentException("ticks must be non-negative, got " + ticks);
        }
        Objects.requireNonNull(stoppedAt, "stoppedAt");
        Objects.requireNonNull(reason, "reason");
    }
}
