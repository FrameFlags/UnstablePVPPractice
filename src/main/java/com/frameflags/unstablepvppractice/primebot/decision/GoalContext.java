package com.frameflags.unstablepvppractice.primebot.decision;

import java.util.Objects;

/**
 * Immutable, primitive-only input to the utility goals.
 *
 * <p>Deliberately free of Minecraft runtime types: no {@code ItemStack}, no
 * world handles, no entity references. That keeps every goal pure and unit
 * testable without {@code Bootstrap}, and keeps the decision pass cheap enough
 * to run once per bot per tick.
 *
 * <p>{@link GoalContextFactory} is the only bridge from the live
 * {@code WorldState} / {@code InventorySnapshot} world into this record.
 *
 * @param tick    server tick this context describes
 * @param self    own vitals, kinematics and movement state
 * @param kit     capability summary of the tracked inventory
 * @param threat  synthesized danger severities
 * @param target  nearest hostile player, or {@code null} when none qualifies
 * @param world   coarse environment facts (ground, ceiling, drops, items)
 */
public record GoalContext(
    long tick,
    SelfFacts self,
    KitFacts kit,
    ThreatFacts threat,
    TargetFacts target,
    WorldFacts world
) {

    public GoalContext {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(kit, "kit");
        Objects.requireNonNull(threat, "threat");
        Objects.requireNonNull(world, "world");
    }

    /** True when a hostile player passed the target filter. */
    public boolean hasTarget() {
        return target != null;
    }

    /** Own health as a fraction of max health, clamped to {@code [0, 1]}. */
    public double selfHealthFraction() {
        return self.healthFraction();
    }

    /**
     * Own vitals and movement state.
     *
     * @param health           current health in HP (includes absorption)
     * @param maxHealth        maximum health in HP
     * @param foodLevel        hunger bar 0..20
     * @param onGround         standing on solid ground
     * @param gliding          elytra deployed
     * @param inLava           body inside lava
     * @param onFire           burning
     * @param inWater          submerged in water
     * @param fallDistance     blocks fallen since leaving ground
     * @param verticalVelocity signed Y velocity in blocks per tick
     */
    public record SelfFacts(
        float health,
        float maxHealth,
        int foodLevel,
        boolean onGround,
        boolean gliding,
        boolean inLava,
        boolean onFire,
        boolean inWater,
        double fallDistance,
        double verticalVelocity
    ) {
        public float healthFraction() {
            if (maxHealth <= 0.0f) return 0.0f;
            float f = health / maxHealth;
            return f < 0.0f ? 0.0f : (f > 1.0f ? 1.0f : f);
        }
    }

    /**
     * Capability summary of the tracked inventory.
     *
     * <p>One flag per {@code ItemCapability} plus the best melee weapon's numbers.
     * Counts are stacks, not items, because goals only need "do I have any".
     */
    public record KitFacts(
        boolean hasMeleeWeapon,
        double meleeAttackDamage,
        int meleeCooldownTicks,
        boolean hasShieldBreak,
        boolean hasShield,
        boolean hasSmashWeapon,
        boolean hasRangedWeapon,
        boolean hasPropulsion,
        boolean hasTeleport,
        boolean hasClutch,
        boolean hasExplosive,
        boolean hasHealItem,
        int healItemCount,
        boolean hasBuffItem,
        boolean hasElytra,
        boolean hasFirework,
        boolean hasAreaDenial,
        boolean hasRangedAmmo,
        boolean hasDeathProtection
    ) {
        /**
         * Backward-compatible view for callers that predate the death
         * protection fact. A kit built this way is treated as unprotected,
         * which is the safe default: only an offhand totem licenses a lethal
         * blast trade.
         */
        public KitFacts(boolean hasMeleeWeapon, double meleeAttackDamage, int meleeCooldownTicks,
                        boolean hasShieldBreak, boolean hasShield, boolean hasSmashWeapon,
                        boolean hasRangedWeapon, boolean hasPropulsion, boolean hasTeleport,
                        boolean hasClutch, boolean hasExplosive, boolean hasHealItem,
                        int healItemCount, boolean hasBuffItem, boolean hasElytra,
                        boolean hasFirework, boolean hasAreaDenial, boolean hasRangedAmmo) {
            this(hasMeleeWeapon, meleeAttackDamage, meleeCooldownTicks, hasShieldBreak,
                hasShield, hasSmashWeapon, hasRangedWeapon, hasPropulsion, hasTeleport,
                hasClutch, hasExplosive, hasHealItem, healItemCount, hasBuffItem,
                hasElytra, hasFirework, hasAreaDenial, hasRangedAmmo, false);
        }

        /**
         * Backward-compatible view for callers that predate the ammo gate.
         * Keeps the seventeen existing construction sites untouched; a kit
         * built this way is treated as having no ammunition, which is the
         * safe default — a bow without arrows must not commit the bot.
         */
        public KitFacts(boolean hasMeleeWeapon, double meleeAttackDamage, int meleeCooldownTicks,
                        boolean hasShieldBreak, boolean hasShield, boolean hasSmashWeapon,
                        boolean hasRangedWeapon, boolean hasPropulsion, boolean hasTeleport,
                        boolean hasClutch, boolean hasExplosive, boolean hasHealItem,
                        int healItemCount, boolean hasBuffItem, boolean hasElytra,
                        boolean hasFirework, boolean hasAreaDenial) {
            this(hasMeleeWeapon, meleeAttackDamage, meleeCooldownTicks, hasShieldBreak,
                hasShield, hasSmashWeapon, hasRangedWeapon, hasPropulsion, hasTeleport,
                hasClutch, hasExplosive, hasHealItem, healItemCount, hasBuffItem,
                hasElytra, hasFirework, hasAreaDenial, false, false);
        }

        /**
         * Backward-compatible view for callers that predate area denial and
         * the ammo gate.
         */
        public KitFacts(boolean hasMeleeWeapon, double meleeAttackDamage, int meleeCooldownTicks,
                        boolean hasShieldBreak, boolean hasShield, boolean hasSmashWeapon,
                        boolean hasRangedWeapon, boolean hasPropulsion, boolean hasTeleport,
                        boolean hasClutch, boolean hasExplosive, boolean hasHealItem,
                        int healItemCount, boolean hasBuffItem, boolean hasElytra,
                        boolean hasFirework) {
            this(hasMeleeWeapon, meleeAttackDamage, meleeCooldownTicks, hasShieldBreak,
                hasShield, hasSmashWeapon, hasRangedWeapon, hasPropulsion, hasTeleport,
                hasClutch, hasExplosive, hasHealItem, healItemCount, hasBuffItem,
                hasElytra, hasFirework, false, false, false);
        }

        private static final KitFacts NONE = new KitFacts(
            false, 0.0, 0, false, false, false, false, false, false, false, false, false, 0, false,
            false, false, false, false, false);

        /** Empty-handed, no mobility: the neutral baseline. */
        public static KitFacts none() {
            return NONE;
        }
    }

    /**
     * Synthesized danger severities, all clamped to {@code [0, 1]}.
     *
     * @param highestSeverity       max severity across all active threats
     * @param projectileSeverity    max severity of projectiles inbound to us
     * @param criticalHealth        health at or below 4 HP
     * @param lowHealth             health at or below 10 HP
     * @param hostileCountWithin16  hostile players within 16 blocks
     */
    public record ThreatFacts(
        double highestSeverity,
        double projectileSeverity,
        boolean criticalHealth,
        boolean lowHealth,
        int hostileCountWithin16
    ) {
        private static final ThreatFacts NONE = new ThreatFacts(0.0, 0.0, false, false, 0);

        /** No active threat. */
        public static ThreatFacts none() {
            return NONE;
        }
    }

    /**
     * Nearest hostile player as seen this tick.
     *
     * @param distance        eye-to-feet distance in blocks
     * @param health          target health in HP
     * @param maxHealth       target max health in HP
     * @param visible         this tick's visibility verdict
     * @param blocking        target is actively blocking with a shield
     * @param sneaking        target is sneaking
     * @param sprinting       target is sprinting
     * @param verticalDelta   target Y minus own Y
     * @param closingVelocity positive when closing in, blocks per tick
     * @param armorValue      target armor points
     * @param username        target display name for diagnostics
     */
    public record TargetFacts(
        double distance,
        float health,
        float maxHealth,
        boolean visible,
        boolean blocking,
        boolean sneaking,
        boolean sprinting,
        double verticalDelta,
        double closingVelocity,
        int armorValue,
        String username,
        boolean usingItem
    ) {
        public TargetFacts {
            username = username == null ? "Unknown" : username;
        }

        public float healthFraction() {
            if (maxHealth <= 0.0f) return 0.0f;
            float f = health / maxHealth;
            return f < 0.0f ? 0.0f : (f > 1.0f ? 1.0f : f);
        }
    }

    /**
     * Coarse environment facts.
     *
     * @param hazardousGround    current feet block is fire/lava/harmful
     * @param dropDistance       blocks of open air under the bot
     * @param underCeiling       ceiling overhead within a few blocks
     * @param nearbyItemEntities dropped item entities within 12 blocks
     */
    public record WorldFacts(
        boolean hazardousGround,
        double dropDistance,
        boolean underCeiling,
        int nearbyItemEntities
    ) {
        private static final WorldFacts NONE = new WorldFacts(false, 0.0, false, 0);

        /** Neutral, featureless environment. */
        public static WorldFacts none() {
            return NONE;
        }
    }
}
