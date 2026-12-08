package com.frameflags.unstablepvppractice.primebot.perception.observation;

import net.minecraft.util.math.BlockPos;

/**
 * Immutable snapshot of the immediate physical blocks and world conditions surrounding PrimeBot.
 */
public record EnvironmentObservation(
    BlockPos feetBlockPos,
    String feetBlockId,
    BlockPos headBlockPos,
    String headBlockId,
    BlockPos groundBlockPos,
    String groundBlockId,
    boolean onGround,
    boolean inWater,
    boolean inLava,
    boolean onFire,
    boolean underCeiling,
    double ceilingHeight,
    int skyLight,
    int blockLight,
    int nearbyLiquidCount,
    int nearbySolidBlockCount,
    double dropDistance
) {
    public EnvironmentObservation {
        feetBlockPos = feetBlockPos == null ? BlockPos.ORIGIN : feetBlockPos;
        headBlockPos = headBlockPos == null ? BlockPos.ORIGIN : headBlockPos;
        groundBlockPos = groundBlockPos == null ? BlockPos.ORIGIN : groundBlockPos;
        feetBlockId = feetBlockId == null ? "minecraft:air" : feetBlockId;
        headBlockId = headBlockId == null ? "minecraft:air" : headBlockId;
        groundBlockId = groundBlockId == null ? "minecraft:air" : groundBlockId;
    }

    public boolean isHazardousGround() {
        return inLava || onFire || feetBlockId.contains("lava") || feetBlockId.contains("fire") || feetBlockId.contains("wither_rose");
    }
}
