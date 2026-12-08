package com.frameflags.unstablepvppractice.primebot.perception.sensor;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import com.frameflags.unstablepvppractice.primebot.bot.PrimeBotPlayerEntity;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EnvironmentObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.HazardObservation;

import java.util.*;

/**
 * Sensor responsible for surveying local block geometry, lighting, headroom, drops,
 * and identifying local hazards (lava, fire, primed TNT, end crystals).
 */
public final class EnvironmentSensor {

    public record EnvironmentSurvey(
        EnvironmentObservation observation,
        List<HazardObservation> hazards
    ) {}

    public EnvironmentSurvey sense(PrimeBotPlayerEntity bot, ServerWorld world) {
        if (bot == null || world == null) {
            return empty();
        }

        ServerPlayerEntity botEntity = bot.getEntity();
        if (botEntity == null) {
            return empty();
        }

        BlockPos feetPos = botEntity.getBlockPos();
        BlockPos headPos = BlockPos.ofFloored(botEntity.getX(), botEntity.getEyeY(), botEntity.getZ());
        BlockPos groundPos = feetPos.down();

        BlockState feetState = world.getBlockState(feetPos);
        BlockState headState = world.getBlockState(headPos);
        BlockState groundState = world.getBlockState(groundPos);

        String feetId = Registries.BLOCK.getId(feetState.getBlock()).toString();
        String headId = Registries.BLOCK.getId(headState.getBlock()).toString();
        String groundId = Registries.BLOCK.getId(groundState.getBlock()).toString();

        boolean inWater = botEntity.isSubmergedInWater() || feetState.getFluidState().isIn(FluidTags.WATER);
        boolean inLava = botEntity.isInLava() || feetState.getFluidState().isIn(FluidTags.LAVA);
        boolean onFire = botEntity.isOnFire() || feetState.isOf(Blocks.FIRE) || feetState.isOf(Blocks.SOUL_FIRE);

        // Ceiling scan
        boolean underCeiling = false;
        double ceilingHeight = 64.0;
        for (int dy = 2; dy <= 8; dy++) {
            BlockPos checkPos = feetPos.up(dy);
            if (world.getBlockState(checkPos).isSolidBlock(world, checkPos)) {
                underCeiling = true;
                ceilingHeight = dy - 1.0;
                break;
            }
        }

        // Drop distance scan (downwards from feet)
        double dropDistance = 0.0;
        for (int dy = 1; dy <= 20; dy++) {
            BlockPos downPos = feetPos.down(dy);
            if (world.getBlockState(downPos).isSolidBlock(world, downPos)) {
                dropDistance = dy - 1.0;
                break;
            }
            if (dy == 20) {
                dropDistance = 20.0; // Deep drop / void
            }
        }

        int skyLight = world.getLightLevel(LightType.SKY, headPos);
        int blockLight = world.getLightLevel(LightType.BLOCK, headPos);

        // Survey neighborhood for solid blocks and hazards
        int solidCount = 0;
        int liquidCount = 0;
        List<HazardObservation> hazards = new ArrayList<>();
        Vec3d botPos = new Vec3d(botEntity.getX(), botEntity.getY(), botEntity.getZ());

        int scanRadius = 4;
        for (int dx = -scanRadius; dx <= scanRadius; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -scanRadius; dz <= scanRadius; dz++) {
                    BlockPos p = feetPos.add(dx, dy, dz);
                    BlockState s = world.getBlockState(p);

                    if (s.isSolidBlock(world, p)) {
                        solidCount++;
                    }
                    if (!s.getFluidState().isEmpty()) {
                        liquidCount++;
                    }

                    Vec3d blockCenter = Vec3d.ofCenter(p);
                    double dist = botPos.distanceTo(blockCenter);

                    if (s.isOf(Blocks.LAVA)) {
                        hazards.add(new HazardObservation(
                            HazardObservation.HazardType.LAVA,
                            blockCenter,
                            dist,
                            HazardObservation.HazardType.LAVA.getDefaultSeverity(),
                            "Lava block at " + p.toShortString()
                        ));
                    } else if (s.isOf(Blocks.FIRE) || s.isOf(Blocks.SOUL_FIRE)) {
                        hazards.add(new HazardObservation(
                            HazardObservation.HazardType.FIRE,
                            blockCenter,
                            dist,
                            HazardObservation.HazardType.FIRE.getDefaultSeverity(),
                            "Fire block at " + p.toShortString()
                        ));
                    } else if (s.isOf(Blocks.WITHER_ROSE)) {
                        hazards.add(new HazardObservation(
                            HazardObservation.HazardType.WITHER_ROSE,
                            blockCenter,
                            dist,
                            HazardObservation.HazardType.WITHER_ROSE.getDefaultSeverity(),
                            "Wither rose at " + p.toShortString()
                        ));
                    } else if (s.isOf(Blocks.POWDER_SNOW)) {
                        hazards.add(new HazardObservation(
                            HazardObservation.HazardType.POWDER_SNOW,
                            blockCenter,
                            dist,
                            HazardObservation.HazardType.POWDER_SNOW.getDefaultSeverity(),
                            "Powder snow at " + p.toShortString()
                        ));
                    }
                }
            }
        }

        // Charged respawn anchors are blocks, not entities, and their blast is the
        // only hazard in the kit that can remove a full-health bot in one click.
        // Scanned wider than the geometry survey because the escape needs a head
        // start; the radius stays bounded to one 13x4x13 pass per environment tick.
        scanChargedAnchors(world, feetPos, botPos, hazards);

        // Entity-based hazards: Primed TNT and End Crystals
        Box hazardEntityBox = botEntity.getBoundingBox().expand(8.0);
        for (TntEntity tnt : world.getEntitiesByClass(TntEntity.class, hazardEntityBox, TntEntity::isAlive)) {
            Vec3d tntPos = new Vec3d(tnt.getX(), tnt.getY(), tnt.getZ());
            double d = botPos.distanceTo(tntPos);
            hazards.add(new HazardObservation(
                HazardObservation.HazardType.TNT_PRIMED,
                tntPos,
                d,
                HazardObservation.HazardType.TNT_PRIMED.getDefaultSeverity(),
                "Primed TNT fuse=" + tnt.getFuse()
            ));
        }

        for (EndCrystalEntity crystal : world.getEntitiesByClass(EndCrystalEntity.class, hazardEntityBox, EndCrystalEntity::isAlive)) {
            Vec3d crystalPos = new Vec3d(crystal.getX(), crystal.getY(), crystal.getZ());
            double d = botPos.distanceTo(crystalPos);
            hazards.add(new HazardObservation(
                HazardObservation.HazardType.END_CRYSTAL,
                crystalPos,
                d,
                HazardObservation.HazardType.END_CRYSTAL.getDefaultSeverity(),
                "End Crystal at " + crystal.getBlockPos().toShortString()
            ));
        }

        // Void hazard
        if (botEntity.getY() < world.getBottomY() + 4) {
            hazards.add(new HazardObservation(
                HazardObservation.HazardType.VOID,
                botPos,
                0.0,
                1.0,
                "Near or below world void boundary"
            ));
        }

        EnvironmentObservation obs = new EnvironmentObservation(
            feetPos,
            feetId,
            headPos,
            headId,
            groundPos,
            groundId,
            botEntity.isOnGround(),
            inWater,
            inLava,
            onFire,
            underCeiling,
            ceilingHeight,
            skyLight,
            blockLight,
            liquidCount,
            solidCount,
            dropDistance
        );

        return new EnvironmentSurvey(obs, List.copyOf(hazards));
    }

    /**
     * Finds charged respawn anchors in a 13x4x13 box around the bot's feet.
     *
     * <p>A charged anchor is only a bomb where the block is not usable
     * ({@link RespawnAnchorBlock#isUsable}); in the Nether it is a spawn point
     * and must not send the bot running. Chargeless anchors are inert. Distance
     * is feet to block centre, the same origin every other hazard uses, so the
     * flee trigger and the blast model speak the same units.
     */
    private static void scanChargedAnchors(ServerWorld world,
                                           BlockPos feetPos,
                                           Vec3d botPos,
                                           List<HazardObservation> hazards) {
        int radius = 6;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos p = feetPos.add(dx, dy, dz);
                    BlockState state = world.getBlockState(p);
                    if (!state.isOf(Blocks.RESPAWN_ANCHOR)) continue;
                    int charges = state.get(RespawnAnchorBlock.CHARGES);
                    if (charges <= 0 || RespawnAnchorBlock.isNether(world)) continue;
                    Vec3d center = Vec3d.ofCenter(p);
                    hazards.add(new HazardObservation(
                        HazardObservation.HazardType.RESPAWN_ANCHOR_CHARGED,
                        center,
                        botPos.distanceTo(center),
                        HazardObservation.HazardType.RESPAWN_ANCHOR_CHARGED.getDefaultSeverity(),
                        "Charged respawn anchor (" + charges + ") at " + p.toShortString()
                    ));
                }
            }
        }
    }

    private static EnvironmentSurvey empty() {
        return new EnvironmentSurvey(
            new EnvironmentObservation(
                BlockPos.ORIGIN, "minecraft:air",
                BlockPos.ORIGIN, "minecraft:air",
                BlockPos.ORIGIN, "minecraft:air",
                true, false, false, false, false, 256.0, 15, 0, 0, 0, 0.0
            ),
            Collections.emptyList()
        );
    }
}
