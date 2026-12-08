package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Rhythmic discipline constants for melee execution.
 *
 * <p>Values extracted from the reference bots' sword controllers
 * (see {@code D:\research_bots\pvp_logic.md} §4.2 W-tap, §4.3 jump-reset,
 * §4.4 spacing, §5.2 exchange constants) and cross-checked against the 1.21.11
 * player attack implementation: vanilla gates both critical hits and sprint
 * knockback behind an attack charge above {@code 0.9}, and only grants a crit
 * while falling and <em>not</em> sprinting. The 0.95 swing floor therefore
 * makes every swing knockback- and crit-eligible; the W-tap latch decides
 * which of the two actually lands.
 */
public final class MeleeRhythm {

    private MeleeRhythm() {}

    // ── Swing timing ────────────────────────────────────────────────────

    /** Only swing at or above this attack charge ({@code ATTACK_AT}). */
    public static final float ATTACK_AT = 0.95f;

    /** Grounded combo swings wait for a fully charged attack ({@code COMBO_ATTACK_AT}). */
    public static final float FULL_CHARGE = 1.0f;

    /** Reference crit floor; subsumed by {@link #ATTACK_AT} but kept for traceability. */
    public static final float CRIT_MIN_CHARGE = 0.92f;

    /** Sprint is released once the charge reaches this point ({@code STOP_SPRINT_AT}). */
    public static final float STOP_SPRINT_AT = 0.85f;

    /** The W-tap latch clears itself below this charge. */
    public static final float LATCH_RESET_BELOW = 0.15f;

    /**
     * Vanilla keeps a damaged entity inside its immunity window while
     * {@code timeUntilRegen > 10}: swings inside it deal no damage. The bot
     * only commits when the counter dropped back to this value.
     */
    public static final int REGEN_WINDOW_TICKS = 10;

    /**
     * Charge floor for the shield-breaking swing. An axe may commit this early
     * because the point is landing it on a raised guard: the block is what gets
     * hit, and the five-second disable is the payoff. Mirrors
     * {@code DefenseRhythm.SHIELD_DISABLE_ATTACK_AT}.
     */
    public static final float GUARD_SWING_AT = 0.60f;

    // ── Ranges ──────────────────────────────────────────────────────────
    //
    // Every range here is eye-to-body-centre, the span the controller feeds
    // into MeleeFacts and the span vanilla measures before its 3.0 reach
    // check. The reference's spacing numbers were horizontal feet-to-feet, so
    // they gain sqrt(h^2 + 0.72^2) when translated (0.72 is the standing
    // eye-to-centre delta).

    /** Vanilla entity interaction range is 3.0; keep a margin for moving targets. */
    public static final double ATTACK_RANGE = 2.8;

    /** The W-tap sprint release only applies inside strike range. */
    public static final double WTAP_RANGE = 3.0;

    /**
     * Jump-reset trigger range ({@code JR_RANGE}). Kept at the swing range: a
     * hop launched from farther out spends its arc outside reach and comes
     * down after the opponent has already closed and hit, which is how live
     * sword duels lost whole cooldown cycles to empty jumps.
     */
    public static final double JUMP_RANGE = ATTACK_RANGE;

    /** Reference's preferred crit distance ({@code CRIT_ZONE_MAX}); jump timing hint. */
    public static final double CRIT_ZONE_MAX = 2.0;

    /**
     * Advance stops here; below the combo leash band the bot holds ground.
     * 1.94 is 1.8 horizontal once the eye-to-centre offset is added.
     */
    public static final double APPROACH_DISTANCE = 1.94;

    /**
     * Combo leash: re-approach only when the target escapes past this
     * ({@code COMBO_SPACING}); 2.79 is 2.7 horizontal.
     */
    public static final double LEASH_DISTANCE = 2.79;

    /**
     * Anti-face-hug floor ({@code STANDOFF_ENTER}); back off below this.
     *
     * <p>1.1 is 0.8 horizontal, and two standing players cannot close past
     * 0.94 eye-to-centre without their boxes overlapping, so this is the
     * smallest value that keeps the back-off branch reachable at all.
     */
    public static final double FACEHUG_DISTANCE = 1.1;

    /** Back-off movement input while invaded. */
    public static final float BACKOFF_INPUT = -0.5f;

    // ── Aim gates ───────────────────────────────────────────────────────

    /** Minimum look-alignment dot product before a swing or jump is allowed. */
    public static final double FACING_DOT = 0.7;

    /** Jump-reset facing gate ({@code JR_FACING_DOT}). */
    public static final double JUMP_FACING_DOT = 0.7;

    /** Jump-reset cooldown in ticks ({@code JR_COOLDOWN}). */
    public static final int JUMP_COOLDOWN_TICKS = 15;

    /** Jump-reset charge gate ({@code JR_CHARGE_THRESHOLD}). */
    public static final float JUMP_CHARGE = 0.85f;

    // ── Friendly-fire guard ─────────────────────────────────────────────

    /** Non-hostile players closer than this to the swing line block attacks. */
    public static final double FRIENDLY_CONE_RANGE = 3.0;

    /** Swing cone half-angle as a dot product: cos(60°) keeps a ±60° cone. */
    public static final double FRIENDLY_CONE_DOT = 0.5;
}
