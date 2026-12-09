package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Primitive snapshot the pure mace solver needs for one tick.
 *
 * <p>No world, entity or {@code Vec3d} references. The controller copies the
 * live values in, and tests build the record by hand. Distances are derived
 * here so the solver and its tests share one convention: eye-to-target-centre
 * for the opportunistic gates, feet-to-feet for the release-height checks, and
 * {@link #targetReach()} for the swing gate because vanilla clips the eye ray
 * against the hitbox rather than measuring to its centre.
 *
 * @param tick                  server tick this snapshot describes
 * @param targetValid           target exists, is alive and matches the hostile filter
 * @param targetVisible         visibility verdict for this tick
 * @param targetChunkLoaded     target chunk is loaded on the server
 * @param targetX               target feet X
 * @param targetY               target feet Y
 * @param targetZ               target feet Z
 * @param targetHeight          target bounding-box height
 * @param targetRegenTicks      remaining hurt-window ticks; vanilla ignores a hit above
 *                              {@link MeleeRhythm#REGEN_WINDOW_TICKS}
 * @param targetVelocityX       target X velocity, blocks per tick
 * @param targetVelocityY       target Y velocity, blocks per tick
 * @param targetVelocityZ       target Z velocity, blocks per tick
 * @param selfX                 own feet X
 * @param selfY                 own feet Y
 * @param selfZ                 own feet Z
 * @param selfEyeY              own eye Y
 * @param selfYaw               own yaw, degrees (vanilla convention)
 * @param selfVelocityY         own Y velocity, blocks per tick
 * @param onGround              own feet are on solid ground
 * @param gliding               own glider is deployed (engine truth)
 * @param fallDistance          own fall distance this tick
 * @param attackCooldown        vanilla attack charge 0..1 (1 = fully charged)
 * @param slowFalling           Slow Falling is active; vanilla refuses smash attacks under it
 * @param groundTicks           consecutive grounded ticks in the current phase
 * @param hasMace               a smash-capable item is tracked
 * @param maceSlot              inventory slot holding the mace (0-8 hotbar, 9-35 backpack), or -1
 * @param hasElytra             a glider is tracked anywhere in the inventory
 * @param elytraSlot            inventory slot the elytra swap is staged from, or -1
 * @param elytraEquipped        chest slot currently holds a glider
 * @param hasFirework           an aerial-boost item is tracked
 * @param fireworkSlot          inventory slot holding the firework, or -1
 * @param hasWindCharge         a self-propulsion item is tracked
 * @param windChargeSlot        inventory slot holding the wind charge, or -1
 * @param hasPearl              a teleport item is tracked for the rocketless chain
 * @param pearlSlot             inventory slot holding the pearl, or -1
 * @param cooldownTicks         remaining rechain cooldown
 * @param travelIntent          the decision engine chose PURSUIT this tick
 */
public record MaceFacts(
    long tick,
    boolean targetValid,
    boolean targetVisible,
    boolean targetChunkLoaded,
    double targetX,
    double targetY,
    double targetZ,
    double targetHeight,
    int targetRegenTicks,
    double targetVelocityX,
    double targetVelocityY,
    double targetVelocityZ,
    double selfX,
    double selfY,
    double selfZ,
    double selfEyeY,
    double selfYaw,
    double selfVelocityY,
    boolean onGround,
    boolean gliding,
    double fallDistance,
    float attackCooldown,
    boolean slowFalling,
    int groundTicks,
    boolean hasMace,
    int maceSlot,
    boolean hasElytra,
    int elytraSlot,
    boolean elytraEquipped,
    boolean hasFirework,
    int fireworkSlot,
    boolean hasWindCharge,
    int windChargeSlot,
    boolean hasPearl,
    int pearlSlot,
    int cooldownTicks,
    boolean travelIntent
) {

    /** Player hitbox half-width; the hostile filter only targets players. */
    private static final double TARGET_HALF_WIDTH = 0.3;

    /** Eye-to-centre distance, the same reach convention the melee pass uses. */
    public double targetDistance() {
        double dx = targetX - selfX;
        double dy = targetCenterY() - selfEyeY;
        double dz = targetZ - selfZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Eye to the nearest point of the target's box.
     *
     * <p>Vanilla clips the attack ray against the hitbox, so a bot standing
     * above the target can be inside reach while eye-to-centre still reads
     * farther than three blocks. The swing gate uses this.
     */
    public double targetReach() {
        double nearestX = Math.clamp(selfX, targetX - TARGET_HALF_WIDTH, targetX + TARGET_HALF_WIDTH);
        double nearestY = Math.clamp(selfEyeY, targetY, targetY + targetHeight);
        double nearestZ = Math.clamp(selfZ, targetZ - TARGET_HALF_WIDTH, targetZ + TARGET_HALF_WIDTH);
        double dx = selfX - nearestX;
        double dy = selfEyeY - nearestY;
        double dz = selfZ - nearestZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Horizontal eye-to-centre distance; altitude changes do not close it. */
    public double targetHorizontalDistance() {
        double dx = targetX - selfX;
        double dz = targetZ - selfZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Own feet minus target feet; positive means the bot is above. */
    public double heightAboveTarget() {
        return selfY - targetY;
    }

    public double targetCenterY() {
        return targetY + targetHeight * 0.5;
    }

    /** The elytra path needs both wings and a rocket. */
    public boolean hasElytraLift() {
        return hasElytra && hasFirework;
    }

    /** True when the bot is already off the ground by any means. */
    public boolean airborne() {
        return !onGround;
    }
}
