package com.frameflags.unstablepvppractice.primebot.decision;

import com.frameflags.unstablepvppractice.primebot.capability.InventorySnapshot;
import com.frameflags.unstablepvppractice.primebot.capability.ItemCapability;
import com.frameflags.unstablepvppractice.primebot.capability.ItemDescriptor;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EntityObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.EnvironmentObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.PlayerObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.ProjectileObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.SelfObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.ThreatObservation;
import com.frameflags.unstablepvppractice.primebot.perception.observation.WorldState;
import com.frameflags.unstablepvppractice.primebot.perception.spatial.VisibilityStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds a {@link GoalContext} from one perception snapshot and one inventory
 * snapshot.
 *
 * <p>The single MC-coupled seam of the decision package: everything upstream
 * of {@link GoalContext} is pure math, everything downstream of this factory
 * is pure records. Tests construct synthetic {@code WorldState}s instead of
 * bootstrapping a server.
 *
 * <p>Target selection rule (Phase 5 is single-target by design):
 * <ol>
 *   <li>candidates are alive, non-creative players that are hostile — no
 *       team, or a different team than the bot's (empty team counts as
 *       hostile); an operator-forced player bypasses this rule</li>
 *   <li>an operator-forced target ({@code /primebot target}) wins over every
 *       candidate, including a teammate, at any distance and through walls;
 *       it only has to be alive and still in the world</li>
 *   <li>prefer the nearest visible candidate</li>
 *   <li>fall back to the nearest unseen candidate: a target that walked out
 *       of the entity scan is chased at any distance, a target merely hidden
 *       behind terrain only to {@link #OCCLUDED_SELECTION_MAX_DISTANCE}</li>
 * </ol>
 *
 * <p>The two unseen bands exist because "not visible" has two meanings. An
 * `OUT_OF_RANGE` player left the 32-block scan after being seen, so chasing
 * it is memory and the chase does not stop when the gap grows. An `OCCLUDED`
 * player is still inside the scan and merely behind a wall; treating it as a
 * target is wallhacking, and in the shared GameTest world it also let one
 * test's arena target another's, since concurrent structures sit about 13
 * blocks apart.
 */
public final class GoalContextFactory {

    /**
     * Entity type string used by {@code EntitySensor} for dropped items —
     * its value is {@code EntityType.getUntranslatedName()}, which trims the
     * translation key to the bare registry path ("item").
     */
    public static final String DROPPED_ITEM_TYPE = "item";

    /**
     * Occluded players are only considered inside this distance. Beyond it the
     * bot would be targeting through a wall; the old Phase 5 band, kept for
     * that reason.
     */
    public static final double OCCLUDED_SELECTION_MAX_DISTANCE = 8.0;

    /** Radius used to count nearby hostiles (outnumbering). */
    public static final double HOSTILE_SCAN_RADIUS = 16.0;

    /** Dropped items farther than this do not count as loot. */
    public static final double LOOT_SCAN_RADIUS = 12.0;

    private GoalContextFactory() {}

    /**
     * @param tick         server tick this context describes
     * @param state        this tick's perception snapshot
     * @param inventory    this tick's tracked inventory snapshot (nullable)
     * @param selfTeamName own scoreboard team name, empty when teamless
     * @return immutable decision context
     */
    public static GoalContext from(long tick,
                                   WorldState state,
                                   InventorySnapshot inventory,
                                   String selfTeamName) {
        return new GoalContext(
            tick,
            selfFacts(state),
            kitFacts(inventory),
            threatFacts(state, selfTeamName),
            targetFacts(state, selfTeamName),
            worldFacts(state));
    }

    // ── Self ────────────────────────────────────────────────────────────

    static GoalContext.SelfFacts selfFacts(WorldState state) {
        SelfObservation self = state.self();
        return new GoalContext.SelfFacts(
            self.health(),
            self.maxHealth(),
            self.foodLevel(),
            self.onGround(),
            self.gliding(),
            self.inLava(),
            self.onFire(),
            self.submergedInWater(),
            self.fallDistance(),
            self.velocity() == null ? 0.0 : self.velocity().y);
    }

    // ── Kit ─────────────────────────────────────────────────────────────

    static GoalContext.KitFacts kitFacts(InventorySnapshot inventory) {
        if (inventory == null) return GoalContext.KitFacts.none();

        var capabilities = inventory.capabilities();
        ItemDescriptor melee = bestMeleeWeapon(inventory);

        int healStacks = 0;
        for (ItemDescriptor descriptor : allDescriptors(inventory)) {
            if (descriptor.capabilities().contains(ItemCapability.CONSUME_HEAL)) {
                healStacks += Math.max(1, descriptor.count());
            }
        }

        return new GoalContext.KitFacts(
            melee != null,
            melee == null ? 0.0 : melee.attackDamage(),
            melee == null ? 0 : melee.cooldownTicks(),
            capabilities.contains(ItemCapability.SHIELD_BREAK),
            capabilities.contains(ItemCapability.DEFENSE_BLOCK),
            capabilities.contains(ItemCapability.SMASH_ATTACK),
            capabilities.contains(ItemCapability.RANGED_PROJECTILE),
            capabilities.contains(ItemCapability.MOBILITY_PROPEL),
            capabilities.contains(ItemCapability.MOBILITY_TELEPORT),
            capabilities.contains(ItemCapability.TERRAIN_CLUTCH),
            capabilities.contains(ItemCapability.EXPLOSIVE_HAZARD),
            capabilities.contains(ItemCapability.CONSUME_HEAL),
            healStacks,
            capabilities.contains(ItemCapability.CONSUME_BUFF),
            capabilities.contains(ItemCapability.GLIDE),
            capabilities.contains(ItemCapability.AERIAL_BOOST),
            capabilities.contains(ItemCapability.AREA_DENIAL),
            capabilities.contains(ItemCapability.RANGED_AMMO),
            inventory.offhand().capabilities().contains(ItemCapability.DEATH_PROTECTION));
    }

    private static ItemDescriptor bestMeleeWeapon(InventorySnapshot inventory) {
        ItemDescriptor best = null;
        for (ItemDescriptor descriptor : allDescriptors(inventory)) {
            if (!descriptor.capabilities().contains(ItemCapability.MELEE_STRIKE)) continue;
            if (best == null || descriptor.attackDamage() > best.attackDamage()) {
                best = descriptor;
            }
        }
        return best;
    }

    private static List<ItemDescriptor> allDescriptors(InventorySnapshot inventory) {
        List<ItemDescriptor> all = new ArrayList<>(inventory.mainInventory().size() + 2);
        all.addAll(inventory.mainInventory());
        all.addAll(inventory.armor().values());
        all.add(inventory.offhand());
        return all;
    }

    // ── Threat ──────────────────────────────────────────────────────────

    static GoalContext.ThreatFacts threatFacts(WorldState state, String selfTeamName) {
        double highest = 0.0;
        for (ThreatObservation threat : state.threats()) {
            if (threat.severity() > highest) highest = threat.severity();
        }

        double projectile = 0.0;
        for (ProjectileObservation p : state.projectiles()) {
            if (p.incomingTowardsBot() && p.threatSeverity() > projectile) {
                projectile = p.threatSeverity();
            }
        }

        int hostiles = 0;
        double radiusSq = HOSTILE_SCAN_RADIUS * HOSTILE_SCAN_RADIUS;
        for (PlayerObservation player : state.players().values()) {
            if (player.creative()) continue;
            if (!isHostile(player.teamName(), selfTeamName)) continue;
            if (player.squaredDistance() <= radiusSq) hostiles++;
        }

        float health = state.self().health();
        return new GoalContext.ThreatFacts(
            UtilityCurve.clamp01(highest),
            UtilityCurve.clamp01(projectile),
            health <= 4.0f,
            health <= 10.0f,
            hostiles);
    }

    // ── Target ──────────────────────────────────────────────────────────

    /**
     * Selects the hostile target for this tick: an operator-forced player
     * first, then the nearest visible hostile, falling back to the nearest
     * hostile within the unseen range. Public so execution controllers
     * (Phase 6+) resolve the exact entity the decision engine scored against.
     *
     * @param state        this tick's perception snapshot
     * @param selfTeamName the bot's team name ({@code ""} for none)
     * @return the chosen observation, or {@code null} when no hostile is in reach
     */
    public static PlayerObservation selectHostileTarget(WorldState state, String selfTeamName) {
        PlayerObservation forced = forcedTarget(state);
        if (forced != null) return forced;

        PlayerObservation bestVisible = null;
        PlayerObservation bestUnseen = null;

        for (PlayerObservation player : state.players().values()) {
            EntityObservation base = player.base();
            // Creative bodies cannot be killed, so chasing one is a visible
            // tell. The forced path above still resolves one when an operator
            // names it, which keeps creative-mode sparring possible.
            if (!base.alive() || player.creative()) continue;
            if (!isHostile(player.teamName(), selfTeamName)) continue;

            if (player.isVisible()) {
                if (closerThan(player, bestVisible)) {
                    bestVisible = player;
                }
            } else if (player.distance() <= unseenLimit(player)) {
                if (closerThan(player, bestUnseen)) {
                    bestUnseen = player;
                }
            }
        }

        return bestVisible != null ? bestVisible : bestUnseen;
    }

    /**
     * Resolves the operator-forced target, if any. The name is matched against
     * the observed players instead of holding an entity reference: the sensor
     * keeps a memory row for a player who walked out of the 32-block scan, so
     * the force survives the target running away without leaking an entity.
     *
     * <p>An operator order outranks the ordinary perception bands. The named
     * player stays the only target at any distance and through walls; distance
     * and visibility gating here used to make {@code /primebot target} silently
     * fall back to whichever hostile happened to be nearby. The force lapses
     * only when the named player is dead or no longer in the world, so the bot
     * does not freeze on a target that cannot be fought.
     */
    private static PlayerObservation forcedTarget(WorldState state) {
        String name = state.self().focusTargetName();
        if (name == null || name.isEmpty()) return null;

        for (PlayerObservation player : state.players().values()) {
            if (!name.equals(player.username())) continue;
            if (!player.base().alive()) return null;
            return player;
        }
        return null;
    }

    /**
     * How far an unseen player still counts as a target.
     *
     * <p>{@code OUT_OF_RANGE} means the player left the scan after being seen,
     * so the chase band is unbounded: the bot remembers the fight until the
     * player leaves the world. Anything else ({@code OCCLUDED},
     * {@code INVALID}) means the bot is looking through a wall and keeps the
     * old 8-block band.
     */
    private static double unseenLimit(PlayerObservation player) {
        return player.base().visibility() == VisibilityStatus.OUT_OF_RANGE
            ? Double.POSITIVE_INFINITY
            : OCCLUDED_SELECTION_MAX_DISTANCE;
    }

    /**
     * Nearest wins, ties go to the lower entity id. The sensors publish
     * immutable maps whose iteration order is unspecified, so without an
     * explicit tie-break two equidistant hostiles would be chosen by hash
     * order, which differs between JVM runs and would make traces
     * irreproducible.
     */
    private static boolean closerThan(PlayerObservation candidate, PlayerObservation current) {
        if (current == null) return true;
        if (candidate.distance() != current.distance()) {
            return candidate.distance() < current.distance();
        }
        return candidate.entityId() < current.entityId();
    }

    static GoalContext.TargetFacts targetFacts(WorldState state, String selfTeamName) {
        PlayerObservation chosen = selectHostileTarget(state, selfTeamName);
        if (chosen == null) return null;

        EntityObservation base = chosen.base();
        return new GoalContext.TargetFacts(
            chosen.distance(),
            chosen.health(),
            chosen.maxHealth(),
            chosen.isVisible(),
            chosen.blocking(),
            chosen.sneaking(),
            chosen.sprinting(),
            base.pos().y - state.self().pos().y,
            base.closingVelocity(),
            chosen.armorValue(),
            chosen.username(),
            chosen.usingItem());
    }

    /**
     * Hostility rule: a teamless player is hostile to everyone; a team player
     * is hostile to anyone outside that team. Two teammates are never targets.
     */
    public static boolean isHostile(String otherTeam, String selfTeam) {
        String other = otherTeam == null ? "" : otherTeam;
        if (other.isEmpty()) return true;
        String mine = selfTeam == null ? "" : selfTeam;
        return !other.equals(mine);
    }

    // ── World ───────────────────────────────────────────────────────────

    static GoalContext.WorldFacts worldFacts(WorldState state) {
        EnvironmentObservation env = state.environment();

        int items = 0;
        double radiusSq = LOOT_SCAN_RADIUS * LOOT_SCAN_RADIUS;
        for (EntityObservation entity : state.entities().values()) {
            if (!isDroppedItem(entity.entityType())) continue;
            if (entity.squaredDistance() <= radiusSq) items++;
        }

        return new GoalContext.WorldFacts(
            env.isHazardousGround(),
            env.dropDistance(),
            env.underCeiling(),
            items);
    }

    /** Accepts the bare type path plus registry-id variants for safety. */
    public static boolean isDroppedItem(String entityType) {
        if (entityType == null) return false;
        return DROPPED_ITEM_TYPE.equals(entityType)
            || "minecraft:item".equals(entityType)
            || "entity.minecraft.item".equals(entityType);
    }
}
