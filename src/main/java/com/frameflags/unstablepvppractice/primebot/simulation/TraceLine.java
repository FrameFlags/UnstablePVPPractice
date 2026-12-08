package com.frameflags.unstablepvppractice.primebot.simulation;

/**
 * One line of a trace file.
 *
 * <p>Traces are append-only JSONL: a header, one line per relative tick, any
 * number of hit lines in engine order, and an end line. The sealed hierarchy
 * lets the codec switch exhaustively, so adding a line type is a compile error
 * at every site that must handle it.
 */
public sealed interface TraceLine
        permits TraceHeader, TraceTick, TraceHit, TraceEnd {
}
