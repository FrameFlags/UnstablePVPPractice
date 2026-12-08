package com.frameflags.unstablepvppractice.primebot.perception.spatial;

/**
 * Categorical line-of-sight visibility classification between PrimeBot and an observed entity or coordinate.
 */
public enum VisibilityStatus {
    /** Target is directly visible with an unobstructed line of sight. */
    VISIBLE,

    /** Line of sight is blocked by solid block geometry. */
    OCCLUDED,

    /** Target exceeds maximum sensory perception distance. */
    OUT_OF_RANGE,

    /** Visibility could not be determined (e.g. target null, dead, or unloaded). */
    INVALID;

    public boolean isVisible() {
        return this == VISIBLE;
    }
}
