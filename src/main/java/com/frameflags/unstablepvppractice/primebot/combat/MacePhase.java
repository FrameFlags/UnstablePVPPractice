package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * The closed vocabulary of the mace opener.
 *
 * <p>The elytra path walks the full eleven-phase ladder; the ground path
 * enters at {@link #LAUNCHING} and skips the elytra-only dance. Keeping the
 * phase in the controller instead of the pure solver means the solver can be
 * replayed from any point in a unit test without building a world.
 */
public enum MacePhase {
    /** No engagement; the cooldown, if any, is still ticking down. */
    IDLE,
    /** Swap the elytra into the chest slot and wait out the equip settle. */
    EQUIPPING,
    /** Leave the ground: jump, then deploy the glider after the jump tick. */
    LAUNCHING,
    /** Rocket climb toward the target's altitude plus the dive reserve. */
    CLIMBING,
    /**
     * Elytra cruise toward a distant target: take off, then glide until the
     * opener band is close enough to hand over to {@link #CLIMBING}.
     */
    TRAVELING,
    /** Stop gliding and stow the elytra at the apex. */
    APEX_UNEQUIP,
    /** Put the elytra back in the chest, still not gliding. */
    APEX_REEQUIP,
    /** Deploy the wings and steer at the lead point. */
    DIVING,
    /** Stop gliding and stow the elytra three blocks above the target. */
    UNEQUIPPING,
    /** Select the mace and swing inside vanilla reach while falling. */
    SMASHING,
    /** Hold a Wind Burst bounce to its apex before re-equipping or rechaining. */
    BOUNCING,
    /** Redeploy the wings after a miss, a dodge, or a landed hit. */
    RECOVERY,
    /** Cooldown and the per-difficulty rechain roll. */
    RECHAINING;

    /**
     * True while the opener needs the mainhand and movement latch.
     *
     * <p>{@link #RECHAINING} is a standing cooldown: the opener has nothing to
     * do until the timer runs out, so the sword has to get the hand and the
     * movement back instead of freezing for the whole backoff window.
     */
    public boolean ownsMainhand() {
        return this != IDLE && this != RECHAINING;
    }

    /** True for phases that only make sense while the bot is off the ground. */
    public boolean isAirborne() {
        return this == LAUNCHING
                || this == CLIMBING
                || this == TRAVELING
                || this == APEX_UNEQUIP
                || this == APEX_REEQUIP
                || this == DIVING
                || this == UNEQUIPPING
                || this == SMASHING
                || this == BOUNCING
                || this == RECOVERY;
    }
}
