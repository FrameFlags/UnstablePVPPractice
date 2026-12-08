package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.List;

/**
 * FNV-1a 64 over the live action stream.
 *
 * <p>The writer folds each sample as it is appended; the reader recomputes the
 * same fold after decoding. Tick, participant name and packed action are all
 * covered, so a reordered row, a swapped participant or a changed flag fails
 * the check. This is the replay proof: the decoded actions must be the actions
 * the run actually executed.
 */
final class RecordingChecksum {

    static final long OFFSET = 0xcbf29ce484222325L;
    static final long PRIME = 0x100000001b3L;

    private RecordingChecksum() {
    }

    static long mix(long checksum, long value) {
        checksum ^= value;
        return checksum * PRIME;
    }

    static long of(List<CombatSample> samples) {
        long checksum = OFFSET;
        for (CombatSample sample : samples) {
            checksum = mix(checksum, sample.tick());
            checksum = mix(checksum, sample.name().hashCode());
            checksum = mix(checksum, sample.action().bits());
        }
        return checksum;
    }
}
