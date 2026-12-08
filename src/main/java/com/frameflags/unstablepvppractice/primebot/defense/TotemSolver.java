package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * The offhand totem decision: one pure function from {@link TotemFacts} to a
 * {@link TotemPlan}.
 *
 * <p>Vanilla's death-protection check only searches the hands, so a totem in
 * the hotbar saves nobody. Rules, in order:
 *
 * <ol>
 *   <li>the offhand already saves a life: hold it,</li>
 *   <li>the offhand holds a shield: never trade a guard for a totem,</li>
 *   <li>a carried totem: swap it in, even over food or another spare item,</li>
 *   <li>otherwise nothing to do.</li>
 * </ol>
 *
 * <p>Rule 3 used to require an empty offhand. The nethpot kit spawns with a
 * golden apple there, so the totem stayed in the hotbar and a 3 HP bot died
 * without a save. The swap puts the displaced item into the totem's old slot,
 * where the eat pass can finally find it.
 */
public final class TotemSolver {

    private TotemSolver() {}

    /**
     * Solves the offhand plan for one tick.
     *
     * @param facts immutable inputs for this tick
     * @return the plan to apply
     */
    public static TotemPlan solve(TotemFacts facts) {
        if (facts.offhandDeathProtection()) {
            return TotemPlan.HOLD;
        }
        if (facts.offhandShield()) {
            return TotemPlan.NONE;
        }
        if (facts.hasCarriedTotem()) {
            return new TotemPlan(TotemPlan.Action.SWAP, facts.totemSlot());
        }
        return TotemPlan.NONE;
    }
}
