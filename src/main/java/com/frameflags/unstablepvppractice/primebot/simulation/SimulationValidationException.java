package com.frameflags.unstablepvppractice.primebot.simulation;

/**
 * A scenario file failed schema validation.
 *
 * <p>Like {@code TuningValidationException}, every message names the offending
 * JSON path so a pack author can fix the file without reading the parser.
 */
public final class SimulationValidationException extends Exception {

    public SimulationValidationException(String message) {
        super(message);
    }

    public SimulationValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
