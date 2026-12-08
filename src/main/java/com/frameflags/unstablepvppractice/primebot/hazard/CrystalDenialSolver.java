package com.frameflags.unstablepvppractice.primebot.hazard;

/**
 * Decides whether to spend a swing popping an opponent's crystal.
 *
 * <p>Denial is a trade, not a reflex: the bot only takes the swing when the
 * blast hurts the opponent more than it hurts the bot and the bot's own
 * self-damage budget still allows it. Popping a crystal from inside its blast
 * radius hands the opponent a free exchange, which is the mistake this gate
 * exists to avoid.
 *
 * <p>The regen window matters twice here. A crystal popped while the target
 * is still immune deals nothing, and a swing spent then also consumes the
 * action cooldown the bot needs for its own placement.
 *
 * <p>No world state is read here; every rule is a unit-test row.
 */
public final class CrystalDenialSolver {

    /** Below this the blast is not worth spending the action cooldown on. */
    public static final double MIN_TARGET_DAMAGE = 4.0;
    /** The target must take meaningfully more than the bot for denial to pay. */
    public static final double MIN_NET_DAMAGE = 1.0;

    public enum Action { DENY, WAIT }

    public record Decision(Action action) {}

    private CrystalDenialSolver() {
    }

    public static Decision decide(double selfDamage,
                                  double targetDamage,
                                  float selfHealth,
                                  int cooldownTicks,
                                  int ticksSinceOwnDetonation) {
        if (cooldownTicks > 0 || !CrystalPacingSolver.allowsPlacement(ticksSinceOwnDetonation)) {
            return new Decision(Action.WAIT);
        }
        if (targetDamage < MIN_TARGET_DAMAGE) return new Decision(Action.WAIT);
        if (selfDamage > ExplosionModel.selfDamageBudget(selfHealth)) {
            return new Decision(Action.WAIT);
        }
        return targetDamage - selfDamage >= MIN_NET_DAMAGE
            ? new Decision(Action.DENY)
            : new Decision(Action.WAIT);
    }
}
