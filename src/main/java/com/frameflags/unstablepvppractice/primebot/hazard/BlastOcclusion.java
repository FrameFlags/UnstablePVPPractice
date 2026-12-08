package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Primitive occlusion test for blast exposure sampling.
 *
 * <p>Vanilla walks the target's bounding box and casts one ray per sample to
 * the explosion origin. The pure sampler cannot touch a world, so the bridge
 * supplies that one ray as this callback. Returning {@code true} means a
 * block intercepts the segment, which makes the sample count as covered.
 *
 * <p>The interface carries no Minecraft types on purpose: every solver row
 * can be tested with a fake occlusion.
 */
@FunctionalInterface
public interface BlastOcclusion {

    /**
     * @param sampleX sample point inside the target bbox
     * @param sampleY sample point inside the target bbox
     * @param sampleZ sample point inside the target bbox
     * @param sourceX explosion origin
     * @param sourceY explosion origin
     * @param sourceZ explosion origin
     * @return true when a block blocks the segment
     */
    boolean blocks(double sampleX, double sampleY, double sampleZ,
                   double sourceX, double sourceY, double sourceZ);

    /** Nothing is ever blocked: the open-air baseline. */
    BlastOcclusion NONE = (sx, sy, sz, ox, oy, oz) -> false;
}
