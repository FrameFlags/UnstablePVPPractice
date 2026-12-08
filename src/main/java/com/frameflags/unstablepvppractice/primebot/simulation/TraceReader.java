package com.frameflags.unstablepvppractice.primebot.simulation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a trace file into memory.
 *
 * <p>Decode errors carry the line number, because a hand-edited trace is the
 * most likely source of one and "unknown trace line type" alone would not say
 * where.
 */
public final class TraceReader {

    private TraceReader() {}

    public static List<TraceLine> read(Path path) throws IOException, SimulationValidationException {
        List<String> raw = Files.readAllLines(path, StandardCharsets.UTF_8);
        List<TraceLine> lines = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            String line = raw.get(i);
            if (line.isBlank()) {
                continue;
            }
            try {
                lines.add(TraceCodec.decode(line));
            } catch (SimulationValidationException e) {
                throw new SimulationValidationException(
                        path.getFileName() + " line " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        return lines;
    }
}
