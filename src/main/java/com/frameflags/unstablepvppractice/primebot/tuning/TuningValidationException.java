package com.frameflags.unstablepvppractice.primebot.tuning;

/**
 * A datapack profile or kit file failed schema validation.
 *
 * <p>The message always names the offending JSON path so a server owner can
 * fix the file without reading the loader source.
 */
public final class TuningValidationException extends Exception {

    public TuningValidationException(String message) {
        super(message);
    }

    public TuningValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
