package com.frameflags.unstablepvppractice.primebot.hazard;

import java.util.List;
import java.util.Objects;

/**
 * Everything the hazard solver needs, as primitives and geometry records.
 *
 * <p>The controller builds this every scan: live bboxes and health from the
 * entity, target facts from perception, item presence from the hotbar, and
 * the bases that passed reach and line-of-sight checks. The solver never
 * asks a world a question.
 *
 * <p>{@code anchorDetonates} is the one dimension fact the solver needs:
 * a respawn anchor used where vanilla treats it as usable (the Nether) sets
 * a spawn point instead of exploding. The controller derives it from
 * {@code RespawnAnchorBlock.isUsable}, so modded dimensions keep working.
 */
public record HazardFacts(
    BlastTarget self,
    float selfArmor,
    float selfToughness,
    float selfProtection,
    boolean selfDeathProtection,
    BlastTarget target,
    float targetArmor,
    float targetToughness,
    float targetProtection,
    boolean targetDeathProtection,
    float targetAbsorption,
    boolean targetVisible,
    boolean hasCrystal,
    boolean hasObsidian,
    boolean hasAnchor,
    boolean hasGlowstone,
    boolean hasCobweb,
    boolean hasLavaBucket,
    int targetBlockX,
    int targetBlockY,
    int targetBlockZ,
    boolean targetFeetReplaceable,
    boolean targetInWeb,
    boolean anchorDetonates,
    HazardCandidate anchorPos,
    int anchorCharges,
    List<HazardCandidate> bases,
    boolean hasWebEscape
) {
    public HazardFacts {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(target, "target");
        anchorCharges = Math.max(0, Math.min(ExplosionModel.MAX_ANCHOR_CHARGES, anchorCharges));
        bases = bases == null ? List.of() : List.copyOf(bases);
    }

    /** Straight-line distance between the two bodies' feet. */
    public double targetDistance() {
        return Math.sqrt(self.squaredDistanceTo(target.x(), target.y(), target.z()));
    }

    public boolean anchorPlaced() {
        return anchorPos != null;
    }

    /**
     * Hard self-damage gate for an explosive plan.
     *
     * <p>The budget keeps a healthy bot out of its own blast. An offhand totem
     * changes the exchange: when the blast kills us and the same blast kills
     * the target, losing the totem is the price of the kill, not a mistake.
     * Without death protection, or when either body survives, the budget
     * stands.
     *
     * <p>The target estimate is armour-aware here even though the plan keeps
     * the bare upper bound. Comparing the bare number against target health
     * called a netherite target dead when the mitigated blast left them
     * standing, so the bot spent its totem for nothing. The trade also has to
     * beat absorption and a held totem, or the blast only pops their totem
     * and leaves them alive at one health.
     */
    public boolean allowsSelfDamage(double selfDamage, double budget, double targetDamage) {
        if (selfDamage <= budget) return true;
        if (!selfDeathProtection || selfDamage < self.health()) return false;
        if (targetDeathProtection) return false;
        double effectiveTargetDamage = ExplosionModel.mitigated(
            targetDamage, targetArmor, targetToughness, targetProtection);
        return effectiveTargetDamage >= target.health() + targetAbsorption;
    }
}
