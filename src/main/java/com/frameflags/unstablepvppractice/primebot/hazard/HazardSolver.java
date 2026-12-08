package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Picks the hazard play for this tick.
 *
 * <p>Priority follows the combo, not the damage table: finish a live anchor
 * cycle, then a crystal (the biggest legal hit), then start an anchor, then
 * area denial. Every explosive branch is gated twice:
 *
 * <ul>
 *   <li>the target must take at least {@link #MIN_TARGET_DAMAGE};</li>
 *   <li>the bot must take at most {@link ExplosionModel#selfDamageBudget}
 *       predicted damage, unless an offhand totem makes a lethal blast that
 *       also kills the target a winning trade
 *       ({@link HazardFacts#allowsSelfDamage}).</li>
 * </ul>
 *
 * <p>An already-obsidian (or bedrock) base outranks a fresh cell before any
 * damage comparison: the crystal is one write away, while a fresh cell spends
 * one write on obsidian and the next scan on the crystal. Ranking them
 * together let a fresh cell win on paper and kept the bot churning bases in a
 * live fight without ever completing a pair.
 *
 * <p>Among bases of the same kind the lowest self damage wins, then the
 * highest target damage, then the base closest to the target. That ordering
 * is the "strictly minimized self-damage" requirement: an occluded or
 * step-down base beats a closer clean line, because the gate is a hard budget
 * and the ranking never trades self damage for target damage.
 *
 * <p>The target estimate stays bare for the damage floor and the plan, but
 * the lethal-trade gate reprices it with the target's armour
 * ({@link HazardFacts#allowsSelfDamage}): that comparison decides whether the
 * bot spends its totem, so it cannot use an upper bound. The self estimate is
 * armor-aware ({@link ExplosionModel#mitigated}) because the budget is a real
 * health gate: without armor the engine's own numbers would refuse every base
 * the bot can reach.
 *
 * <p>Anchor branches also require {@link HazardFacts#anchorDetonates()}: a
 * respawn anchor used in the Nether sets a spawn point instead of exploding,
 * so placing or charging one there would burn items and stand still.
 */
public final class HazardSolver {

    /** A blast must be worth the exposure. */
    public static final double MIN_TARGET_DAMAGE = 8.0;
    /**
     * Vanilla survival reach for block interaction.
     *
     * <p>The web and lava gates compare it against the feet-to-feet distance,
     * while the bridge ray runs from the eye to the support top: about 1.62
     * blocks of vertical offset at the same level. A target 3.66 to 4.0 blocks
     * out therefore gets a plan the controller refuses to aim at. The bot
     * retries on the next scan instead of writing a stray block; widening the
     * gate would need the controller's real eye position, not a guess here.
     */
    public static final double PLACE_REACH = 4.0;
    /**
     * Area denial must not land under the bot's own feet.
     *
     * <p>Named for the pour that introduced the gate. A web trapped the bot
     * just as surely in the one case the two placements share: the destination
     * cell is the one the bot occupies. Both plans use the same footprint.
     */
    public static final double LAVA_SELF_CLEARANCE = 1.5;

    public HazardPlan solve(HazardFacts facts, BlastOcclusion occlusion) {
        if (facts == null || occlusion == null) return HazardPlan.none();
        if (!facts.targetVisible()) return HazardPlan.none();
        if (facts.self().health() <= 0.0f || facts.target().health() <= 0.0f) {
            return HazardPlan.none();
        }

        double budget = ExplosionModel.selfDamageBudget(facts.self().health());

        HazardPlan cycle = anchorCycle(facts, occlusion, budget);
        if (cycle != null) return cycle;

        HazardPlan crystal = crystalPlan(facts, occlusion, budget);
        if (crystal != null) return crystal;

        HazardPlan anchor = anchorPlacement(facts, occlusion, budget);
        if (anchor != null) return anchor;

        HazardPlan web = webPlan(facts);
        if (web != null) return web;

        HazardPlan lava = lavaPlan(facts);
        return lava == null ? HazardPlan.none() : lava;
    }

    /**
     * Detonate the anchor as soon as one charge is in it, or add the first
     * charge when the anchor is still empty. Extra charges only add delay:
     * vanilla's anchor power is the same at one charge as at four, and the
     * research is explicit that one-charge spam is the consistent play.
     * An empty anchor with no glowstone is dead weight and falls through.
     */
    private HazardPlan anchorCycle(HazardFacts facts, BlastOcclusion occlusion, double budget) {
        if (!facts.anchorDetonates()) return null;
        HazardCandidate anchor = facts.anchorPos();
        if (anchor == null) return null;

        Prediction p = predict(facts, anchor, ExplosionModel.ANCHOR_POWER, true, occlusion);
        if (p.targetDamage < MIN_TARGET_DAMAGE
                || !facts.allowsSelfDamage(p.selfDamage, budget, p.targetDamage)) {
            return null;
        }

        if (facts.anchorCharges() > 0) {
            return HazardPlan.of(HazardAction.DETONATE_ANCHOR, anchor, p.targetDamage, p.selfDamage);
        }
        if (facts.hasGlowstone()) {
            return HazardPlan.of(HazardAction.CHARGE_ANCHOR, anchor, p.targetDamage, p.selfDamage);
        }
        return null;
    }

    /**
     * A crystal on an existing base is one write from the hit; a fresh cell
     * needs obsidian first and only pays off on the next scan. Prefer the
     * existing base before comparing damage, so a slightly better fresh cell
     * cannot restart the two-step combo while a usable base stands empty.
     */
    private HazardPlan crystalPlan(HazardFacts facts, BlastOcclusion occlusion, double budget) {
        if (!facts.hasCrystal()) return null;

        HazardPlan onExisting = bestCrystal(facts, occlusion, budget, true);
        if (onExisting != null) return onExisting;
        if (!facts.hasObsidian()) return null;
        return bestCrystal(facts, occlusion, budget, false);
    }

    private HazardPlan bestCrystal(HazardFacts facts, BlastOcclusion occlusion, double budget,
                                   boolean existingBase) {
        HazardCandidate bestBase = null;
        Prediction best = null;
        for (HazardCandidate base : facts.bases()) {
            if (base.obsidianBase() != existingBase) continue;

            Prediction p = predict(facts, base, ExplosionModel.CRYSTAL_POWER, false, occlusion);
            if (p.targetDamage < MIN_TARGET_DAMAGE
                    || !facts.allowsSelfDamage(p.selfDamage, budget, p.targetDamage)) {
                continue;
            }
            if (better(p, best)) {
                best = p;
                bestBase = base;
            }
        }
        if (bestBase == null) return null;
        return HazardPlan.of(
            existingBase ? HazardAction.PLACE_CRYSTAL : HazardAction.PLACE_OBSIDIAN,
            bestBase, best.targetDamage, best.selfDamage);
    }

    private HazardPlan anchorPlacement(HazardFacts facts, BlastOcclusion occlusion, double budget) {
        if (!facts.anchorDetonates() || !facts.hasAnchor() || facts.anchorPlaced()) return null;

        HazardCandidate bestBase = null;
        Prediction best = null;
        for (HazardCandidate base : facts.bases()) {
            // An obsidian cell is already a support block, so the anchor
            // cannot take its place; including it would predict a blast from
            // a block that never exists.
            if (base.obsidianBase()) continue;

            Prediction p = predict(facts, base, ExplosionModel.ANCHOR_POWER, true, occlusion);
            if (p.targetDamage < MIN_TARGET_DAMAGE
                    || !facts.allowsSelfDamage(p.selfDamage, budget, p.targetDamage)) {
                continue;
            }
            if (better(p, best)) {
                best = p;
                bestBase = base;
            }
        }
        return bestBase == null ? null
            : HazardPlan.of(HazardAction.PLACE_ANCHOR, bestBase, best.targetDamage, best.selfDamage);
    }

    private HazardPlan webPlan(HazardFacts facts) {
        if (!facts.hasCobweb() || !facts.targetFeetReplaceable() || facts.targetInWeb()) {
            return null;
        }
        // The bot has to cross the web to reach a webbed target. Carrying no
        // way out turns crowd control into a self-trap.
        if (!facts.hasWebEscape()) return null;
        if (facts.targetDistance() > PLACE_REACH || selfTooClose(facts)) return null;
        return HazardPlan.of(HazardAction.PLACE_WEB,
            facts.targetBlockX(), facts.targetBlockY(), facts.targetBlockZ());
    }

    private HazardPlan lavaPlan(HazardFacts facts) {
        if (!facts.hasLavaBucket() || !facts.targetFeetReplaceable()) return null;
        if (facts.targetDistance() > PLACE_REACH || selfTooClose(facts)) return null;

        return HazardPlan.of(HazardAction.PLACE_LAVA,
            facts.targetBlockX(), facts.targetBlockY(), facts.targetBlockZ());
    }

    private static boolean selfTooClose(HazardFacts facts) {
        double dx = facts.self().x() - (facts.targetBlockX() + 0.5);
        double dz = facts.self().z() - (facts.targetBlockZ() + 0.5);
        return Math.sqrt(dx * dx + dz * dz) < LAVA_SELF_CLEARANCE;
    }

    /** Lower self damage, then higher target damage, then closer to the target. */
    private static boolean better(Prediction candidate, Prediction current) {
        if (current == null) return true;
        if (candidate.selfDamage < current.selfDamage - 1.0e-6) return true;
        if (candidate.selfDamage > current.selfDamage + 1.0e-6) return false;
        if (candidate.targetDamage > current.targetDamage + 1.0e-6) return true;
        if (candidate.targetDamage < current.targetDamage - 1.0e-6) return false;
        return candidate.targetSquaredDistance < current.targetSquaredDistance;
    }

    private static Prediction predict(HazardFacts facts, HazardCandidate base, double power,
                                      boolean anchorOrigin, BlastOcclusion occlusion) {
        double ox = anchorOrigin ? base.anchorX() : base.crystalX();
        double oy = anchorOrigin ? base.anchorY() : base.crystalY();
        double oz = anchorOrigin ? base.anchorZ() : base.crystalZ();

        double self = ExplosionModel.mitigated(
            BlastExposure.damage(facts.self(), ox, oy, oz, power, occlusion),
            facts.selfArmor(), facts.selfToughness(), facts.selfProtection());
        double target = BlastExposure.damage(facts.target(), ox, oy, oz, power, occlusion);
        return new Prediction(self, target, facts.target().squaredDistanceTo(ox, oy, oz));
    }

    private record Prediction(double selfDamage, double targetDamage, double targetSquaredDistance) {}
}
