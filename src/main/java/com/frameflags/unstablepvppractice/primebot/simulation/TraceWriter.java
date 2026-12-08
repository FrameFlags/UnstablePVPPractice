package com.frameflags.unstablepvppractice.primebot.simulation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Writes a complete trace atomically: temp file, then move.
 *
 * <p>A crash mid-write must never leave a truncated trace that the replay
 * command would read as a valid short fight.
 */
public final class TraceWriter {

    private TraceWriter() {}

    public static void write(Path path, List<TraceLine> lines) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        StringBuilder out = new StringBuilder(lines.size() * 128);
        for (TraceLine line : lines) {
            out.append(TraceCodec.encode(line)).append('\n');
        }
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, out, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
