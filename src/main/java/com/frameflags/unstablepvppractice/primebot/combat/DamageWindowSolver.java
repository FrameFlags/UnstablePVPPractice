package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * One owner for the target's damage window: one pure function from
 * {@link DamageWindowFacts} to a {@link DamageWindowPlan}.
 *
 * <p>Vanilla discards every damage instance while {@code timeUntilRegen > 10},
 * so a bot that spends the window twice pays for the second hit and gets
 * nothing. Before this solver four places each answered the question
 * separately: the melee swing gate, the mace smash gate, the crystal pacing
 * solver (which only knew about the bot's own blast) and the crystal punch
 * (which did not ask at all). The measured cost was 13 crystals punched inside
 * a closed window, none of which dealt damage.
 *
 * <p>Rules:
 *
 * <ol>
 *   <li>a closed window spends nothing, whatever is ready; the plan reports how
 *       many ticks the caller has to wait,</li>
 *   <li>an open window is spent by the largest ready instance; a smaller ready
 *       instance is suppressed, because landing the sword first closes the
 *       window on the mace or the crystal behind it,</li>
 *   <li>readiness is the caller's business - reach, attack charge, cooldown and
 *       ammo all live in the controllers - so the solver only ranks,</li>
 *   <li>a crystal may be placed only while the window is open. The blast lands
 *       two ticks after the placement, so a crystal placed into a closed window
 *       is a blast vanilla throws away. Waiting on a crystal that is already
 *       placed is the opposite mistake and was measured too: the target leaves
 *       or denies it. The placement is what waits.</li>
 * </ol>
 */
public final class DamageWindowSolver {

    private DamageWindowSolver() {}

    /**
     * True when vanilla will let a hit through this tick.
     *
     * <p>{@code LivingEntity} sets {@code timeUntilRegen} to 20 on a hit and
     * discards damage while it is above {@link MeleeRhythm#REGEN_WINDOW_TICKS},
     * so this comparison is the whole gate. It lives here so the four callers
     * cannot drift apart.
     */
    public static boolean windowOpen(int targetRegenTicks) {
        return targetRegenTicks <= MeleeRhythm.REGEN_WINDOW_TICKS;
    }

    /** Ticks left before the window reopens, {@code 0} when it is already open. */
    public static int ticksUntilOpen(int targetRegenTicks) {
        int wait = targetRegenTicks - MeleeRhythm.REGEN_WINDOW_TICKS;
        return Math.max(0, wait);
    }

    public static DamageWindowPlan solve(DamageWindowFacts facts) {
        if (facts == null) return DamageWindowPlan.idle();

        if (!windowOpen(facts.targetRegenTicks())) {
            return DamageWindowPlan.hold(ticksUntilOpen(facts.targetRegenTicks()));
        }

        DamageWindowPlan.Instance best = DamageWindowPlan.Instance.NONE;
        double bestDamage = 0.0;
        for (DamageWindowPlan.Instance instance : DamageWindowPlan.Instance.values()) {
            if (instance == DamageWindowPlan.Instance.NONE) continue;
            if (!facts.readyOf(instance)) continue;
            double damage = facts.damageOf(instance);
            // Strictly greater keeps a tie on the earlier, cheaper instance:
            // an equal-damage crystal costs a crystal and a base block.
            if (damage > bestDamage) {
                best = instance;
                bestDamage = damage;
            }
        }
        return best == DamageWindowPlan.Instance.NONE
            ? DamageWindowPlan.idle()
            : DamageWindowPlan.spend(best, bestDamage);
    }

    /**
     * Whether a queued crystal outranks the sword for this tick's window.
     *
     * <p>The hazard pass runs before the melee pass, so a crystal it placed or
     * punched is due to detonate next tick. A sword swing now would spend the
     * window first and vanilla would discard the blast. The crystal only wins
     * the tick it is queued and only when its prediction beats a charged swing,
     * so this can never become a hold.
     */
    public static boolean crystalOutranksMelee(int targetRegenTicks,
                                               boolean crystalQueued,
                                               double crystalDamage,
                                               double meleeDamage) {
        if (!crystalQueued || crystalDamage <= 0.0) return false;
        DamageWindowFacts facts = new DamageWindowFacts(targetRegenTicks,
            true, crystalDamage,
            false, 0.0, false, 0.0,
            true, meleeDamage,
            false, 0.0);
        return solve(facts).allows(DamageWindowPlan.Instance.CRYSTAL);
    }

    /**
     * Whether a damaging crystal placement may proceed this tick.
     *
     * <p>Kept as its own entry point because the placement is queued a tick
     * before the punch: gating the placement is what keeps the crystal out of
     * the window without exposing it while it waits.
     */
    public static boolean mayPlaceCrystal(int targetRegenTicks) {
        return windowOpen(targetRegenTicks);
    }
}
