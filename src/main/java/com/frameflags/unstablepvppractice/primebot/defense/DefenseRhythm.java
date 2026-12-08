package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Defensive execution constants: shield discipline, counter-turtle breaks,
 * water clutches and consumables.
 *
 * <p>Values are carried from the reference bots (see
 * {@code D:\research_bots\pvp_logic.md} §6.1 ShieldController, §6.2 Healing,
 * §6.3 Potions, §7.3 Clutch, §4.2 {@code SHIELD_DISABLE_ATTACK_AT}) and are
 * annotated where the execution differs from the reference on purpose.
 */
public final class DefenseRhythm {

    private DefenseRhythm() {}

    // ── Shield ──────────────────────────────────────────────────────────

    /** Raise on the charge slope this many ticks ahead of the projected hit. */
    public static final int PREDICT_LEAD_TICKS = 5;

    /** Charge samples used for the slope estimate. */
    public static final int PREDICT_SAMPLE_TICKS = 5;

    /** Predicted-charge floor before the guard comes up. */
    public static final float MIN_BLOCK_CHARGE = 0.5f;

    /** Auto-lower after this many raised ticks. */
    public static final int MAX_BLOCK_TICKS = 40;

    /** Ticks between lowering and the next raise. */
    public static final int REBLOCK_COOLDOWN_TICKS = 2;

    /** Raise only inside this distance. */
    public static final double SHIELD_RANGE = 4.5;

    /**
     * Already inside melee range: treat as a threat even without a measured
     * approach speed, because a full-charge hit can land from here.
     */
    public static final double RUSH_RANGE = 3.8;

    /** Minimum closing speed (blocks/tick) that counts as an approach. */
    public static final double APPROACH_MIN_SPEED = 0.12;

    /** Enemy look alignment (dot product) that counts as being aimed at us. */
    public static final double AIMED_DOT = 0.5;

    /** Threat must persist this many ticks before the guard goes up. */
    public static final int SUSTAIN_TICKS = 2;

    /** Minimum hold once a hit has been absorbed. */
    public static final int BLOCKHIT_MIN_HOLD_TICKS = 14;

    /** Axe swings may fire this early against a raised shield. */
    public static final float SHIELD_DISABLE_ATTACK_AT = 0.60f;

    /** Charge drop between samples that marks an enemy swing. */
    public static final float SWING_DROP = 0.5f;

    /** Horizontal range at which a falling mace counts as a dive on us. */
    public static final double MACE_DIVE_RANGE = 8.0;

    /** The diver's feet must be at least this far above ours. */
    public static final double MACE_DIVE_MIN_HEIGHT = 0.5;

    /** Downward speed (blocks/tick) that separates a dive from a jump. */
    public static final double MACE_DIVE_FALL_SPEED = -0.2;

    /**
     * Fast-fall speed that raises the guard even with no smash weapon visible.
     * An attacker can swap the mace away during a long drop; by the time the
     * impact is close there is no weapon signal left to trigger the dive rule.
     */
    public static final double HIDDEN_SMASH_FALL_SPEED = -1.0;

    /**
     * Keep the guard up this many ticks past the last dive signal. On the
     * impact tick the attacker often shows the follow-up sword already, and a
     * one-tick weapon swap must not disarm the guard before the hit lands.
     */
    public static final int MACE_DIVE_HOLD_TICKS = 4;

    // ── Shield break (counter-turtle) ───────────────────────────────────

    /** Maximum ticks waiting for a queued hotbar slot change to land. */
    public static final int SWAP_TIMEOUT_TICKS = 10;

    /** How long the axe is kept out waiting for the guard to drop. */
    public static final int GUARD_WINDOW_MAX_TICKS = 20;

    /**
     * The guard swing only opens after the axe has been out this long: a
     * same-tick swap-and-swing would land on a shield that never had a chance
     * to come down, which is exactly the behavior this phase forbids.
     */
    public static final int GUARD_WINDUP_TICKS = 3;

    /** Ticks before another shield-break sequence may start. */
    public static final int BREAK_REENTRY_COOLDOWN_TICKS = 10;

    // ── Consumables ─────────────────────────────────────────────────────

    /** Eat when health drops to or below this. */
    public static final float LOW_HP = 10.0f;

    /**
     * Health at or below which a bite may start with space to eat.
     *
     * <p>Measured crossover, not a guess: {@code SustainGoal} only outbids
     * {@code MELEE_ENGAGE} from 12 HP down (weighted 0.82 against 0.94 at 12,
     * 0.07 at 15). Between 12 and {@link #LOW_HP} the selector therefore asks
     * for a bite while this pass refused to start one, so the bot stood in
     * SUSTAIN doing nothing until it dropped to 10 - and at 10 the enemy is
     * usually already in melee, where eating is a coin flip.
     *
     * <p>The corpus agrees on both ends: the operator starts a bite at 10.2
     * health on average, and the bot averaged 4.8.
     */
    public static final float PROACTIVE_EAT_HP = 12.0f;

    /** Being defensive ends here; above this the bot stops treating eating as urgent. */
    public static final float SAFE_HP = 14.0f;

    /** Critical health: alone enough to justify eating inside a fight. */
    public static final float CRITICAL_HP = 6.0f;

    /** Eat when the food bar drops to or below this. */
    public static final int HUNGRY_FOOD = 10;

    /**
     * Preferred disengage distance before eating (reference: 12). Execution
     * accepts the plan's own sustain range, which is 8 blocks.
     */
    public static final double EAT_MIN_DISTANCE = 8.0;

    /** Reference disengage distance; kept for traceability. */
    public static final double SAFE_EAT_DISTANCE = 12.0;

    /** A target inside this distance aborts an in-progress bite. */
    public static final double PANIC_DISTANCE = 3.0;

    /** Ticks after finishing a bite before the next one starts. */
    public static final int EAT_COOLDOWN_TICKS = 20;

    /** Self-splash at or below this health. */
    public static final float SPLASH_HEAL_HP = 8.0f;

    /**
     * Self-splash while the enemy is this close. A healing splash is instant
     * and its burst stays short of the target at the 8-block sustain standoff,
     * so waiting for point-blank only wastes the potions the nethpot kit carries.
     */
    public static final double SPLASH_THROW_RANGE = 8.0;

    /** Pitch for a self-splash: straight down, so the potion bursts at the feet. */
    public static final float THROW_PITCH_SELF = 90.0f;

    // ── Clutch (water bucket) ───────────────────────────────────────────

    /** Falls shorter than this are not worth a bucket. */
    public static final double CLUTCH_MIN_FALL = 4.0;

    /** Place the water once the ground is this close. */
    public static final double CLUTCH_PLACE_BELOW = 2.5;

    /** Placement must stay inside this distance below the feet. */
    public static final double CLUTCH_REACH = 4.5;

    /** Give up fishing the water back up after this many ticks. */
    public static final int CLUTCH_PICKUP_MAX_TICKS = 20;
}
