package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * A base block the hazard combo can use.
 *
 * <p>For a crystal or an anchor {@code (x, y, z)} is the support block: the
 * obsidian the crystal sits on, or the cell that becomes the anchor. The
 * blast origin follows the hazard, not the candidate, so one scan can feed
 * both hazards.
 *
 * @param obsidianBase true when the block is already obsidian or bedrock and
 *                     the crystal can be placed without a base step
 */
public record HazardCandidate(int x, int y, int z, boolean obsidianBase) {

    /** Crystal entity origin: block center one cell above the base. */
    public double crystalX() { return x + 0.5; }
    public double crystalY() { return y + 1.0; }
    public double crystalZ() { return z + 0.5; }

    /** Anchor origin: block center. */
    public double anchorX() { return x + 0.5; }
    public double anchorY() { return y + 0.5; }
    public double anchorZ() { return z + 0.5; }
}
