package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Vanilla explosion damage, reduced to its two inputs.
 *
 * <p>Both hazards share one equation and differ only in power and origin:
 * an End Crystal detonates with power {@code 6.0} at its entity position; a
 * Respawn Anchor detonates with power {@code 5.0} at the block center. The
 * numbers come from the loom-named 1.21.11 bytecode
 * ({@code EndCrystalEntity.kill}, {@code RespawnAnchorBlock}), and the
 * equation from {@code ExplosionImpl.calculateDamage}:
 *
 * <pre>
 *   radius = power * 2
 *   i      = (1 - distance / radius) * exposure
 *   damage = ((i * i + i) / 2) * 7 * radius + 1
 * </pre>
 *
 * <p>Outside the radius the model returns {@code 0.0}: vanilla's negative
 * {@code i} no longer describes a hit. Inside it the terminal {@code +1}
 * means even a fully covered body takes minimum damage, which is why a
 * "safe" placement still needs the health budget, not just zero exposure.
 */
public final class ExplosionModel {

    /** Crystal explosion power, verified in {@code EndCrystalEntity.kill}. */
    public static final double CRYSTAL_POWER = 6.0;
    /** Anchor explosion power, verified in {@code RespawnAnchorBlock}. */
    public static final double ANCHOR_POWER = 5.0;
    /** A charged anchor holds at most this many glowstone uses. */
    public static final int MAX_ANCHOR_CHARGES = 4;

    private ExplosionModel() {}

    /** Full blast diameter in blocks: the distance where damage reaches zero. */
    public static double radius(double power) {
        return power * 2.0;
    }

    /**
     * Damage from one blast.
     *
     * @param power    {@link #CRYSTAL_POWER} or {@link #ANCHOR_POWER}
     * @param distance distance from the target's feet to the blast origin
     * @param exposure unobstructed fraction of the target bbox, {@code [0, 1]}
     * @return damage, or {@code 0.0} outside the blast radius
     */
    public static double damage(double power, double distance, double exposure) {
        if (power <= 0.0) return 0.0;
        double d = Math.max(0.0, distance);
        double radius = radius(power);
        if (d >= radius) return 0.0;
        double clampedExposure = exposure < 0.0 ? 0.0 : Math.min(1.0, exposure);
        double i = (1.0 - d / radius) * clampedExposure;
        return ((i * i + i) / 2.0) * 7.0 * radius + 1.0;
    }

    /**
     * Damage a body actually takes from a blast it cannot dodge.
     *
     * <p>{@link #damage} deliberately prices the blast as if the body were
     * bare, which is the right upper bound for the target but the wrong number
     * to compare against a health budget: full netherite with protection
     * enchantments takes a fraction of it. Without this step every base inside
     * placement reach looks like suicide and the crystal plan never fires, which
     * is exactly what a live crystal duel showed.
     *
     * <p>Both steps are vanilla's: armor reduction from {@code DamageUtil
     * .getDamageLeft} ({@code clamp(armor - damage / (2 + toughness / 4),
     * armor * 0.2, 20) / 25}) and enchantment protection from
     * {@code DamageUtil.getInflictedDamage} ({@code 1 - clamp(protection, 0,
     * 20) / 25}). Order matters and is the engine's: armor first.
     */
    public static double mitigated(double damage, double armor, double toughness, double protection) {
        if (damage <= 0.0) return 0.0;
        double a = 2.0 + toughness / 4.0;
        double reduction = clamp(armor - damage / a, armor * 0.2, 20.0) / 25.0;
        double afterArmor = damage * (1.0 - reduction);
        return afterArmor * (1.0 - clamp(protection, 0.0, 20.0) / 25.0);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Damage the self-damage budget allows.
     *
     * <p>A flat percentage keeps the rule readable at every health level,
     * with a small absolute floor so a nearly dead bot can still use a fully
     * occluded crystal instead of refusing the only play it has.
     *
     * <p>The percentage is what one armored crystal pop costs at placement
     * range, so a full-health bot gets one trade and a hurt bot does not get
     * a second one. It is compared against {@link #mitigated}, never against
     * the bare estimate.
     */
    public static double selfDamageBudget(float health) {
        return Math.max(3.0, Math.max(0.0f, health) * 0.4);
    }
}
