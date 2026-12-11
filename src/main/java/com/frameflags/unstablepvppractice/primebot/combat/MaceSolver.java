package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Pure state machine for the ground wind-charge and elytra-mace openers.
 *
 * <p>The solver owns transitions, not the controller. That keeps every row
 * testable without a server and makes the controller a thin action bridge. All
 * constants come from the PvP research, except the smash reach, which is the
 * vanilla player interaction range.
 *
 * <p>The elytra path is the full eleven-phase ladder; the ground path reuses
 * {@link MacePhase#LAUNCHING}, {@link MacePhase#CLIMBING},
 * {@link MacePhase#SMASHING} and {@link MacePhase#RECOVERY} with a wind charge
 * instead of rockets. Falling with a mace and a valid target is also a legal
 * opportunistic smash from {@link MacePhase#IDLE}.
 */
public final class MaceSolver {

    /** Vanilla {@code MaceItem.shouldDealAdditionalDamage} floor. */
    public static final double MIN_FALL = 1.5;
    /** Wind charge alone cannot open from farther than this. */
    // Wider so the lift actually fires in fights: recorded episodes showed the
    // bot holding a wind charge for a single tick because the target was
    // rarely inside the old 7-block gate at a moment it stood on the ground.
    public static final double GROUND_TRIGGER_RANGE = 12.0;

    /** Minimum upward velocity after a Wind Burst smash to hold the bounce. */
    public static final double WIND_BURST_BOUNCE_VELOCITY = 0.3;

    /** Safety ceiling on ticks spent rising in {@link MacePhase#BOUNCING}. */
    private static final int BOUNCE_MAX_TICKS = 30;
    /** A ground launch that stays airborne longer than this is a failure. */
    public static final int GROUND_MAX_AIRBORNE = 80;
    /** A ground launch that never reaches a smash gets this cooldown. */
    public static final int GROUND_COOLDOWN = 40;
    /** Climb tick at which a held pearl teleports the bot above the target. */
    public static final int PEARL_THROW_TICK = 8;
    /** Research climb reserve above the target. */
    public static final double ELYTRA_TARGET_HEIGHT = 10.0;
    /** Research release height above the target. */
    public static final double ELYTRA_UNEQUIP_HEIGHT = 3.0;
    /** Research maximum release distance. */
    public static final double ELYTRA_SMASH_RANGE = 8.0;
    /** Research opener trigger range. */
    public static final double ELYTRA_TRIGGER_RANGE = 40.0;
    /** Cruise ends and the dive ladder takes over inside this range. */
    public static final double TRAVEL_HANDOFF_RANGE = 24.0;
    /** A cruise that has not closed the gap in this long gives up. */
    public static final int TRAVEL_TIMEOUT = 400;
    /** Consecutive ground ticks allowed for a takeoff before the opener parks itself. */
    public static final int TRAVEL_GROUND_TIMEOUT = 40;
    /** Opener band lower shoulder, mirrored from MaceDiveGoal. */
    public static final double BAND_MIN = 6.0;
    /** Chest swap needs a few ticks before vanilla sees the new chest item. */
    public static final int ELYTRA_EQUIP_SETTLE = 3;
    /** Chunk-stall guard: no phase may run longer than this. */
    public static final int ELYTRA_MAX_PHASE = 200;
    /**
     * Ticks allowed for the wings to deploy before the opener parks itself.
     * An elytra cannot deploy while the bot is in water, and the old retry
     * path sat in CLIMBING forever because the phase timeout was checked only
     * after the deployment attempt. Ten ticks is well past the one-tick
     * actuation delay, so a real deploy is never cut short.
     */
    public static final int GLIDE_START_TICKS = 10;
    /** Research base cooldown before the difficulty multiplier. */
    public static final int ELYTRA_COOLDOWN = 12;
    /** Wait after a failed rechain roll before a fresh engagement. */
    public static final int RECHAIN_BACKOFF = 40;
    /** One rocket every this many climb ticks. */
    public static final int FIREWORK_INTERVAL = 8;
    /**
     * Vanilla player interaction range for the actual smash swing. The gate
     * measures eye to the nearest point of the target's box, because vanilla
     * clips the attack ray against the hitbox rather than its centre.
     */
    public static final double SMASH_ATTACK_RANGE = 3.0;
    /**
     * Maximum ticks in the smash window. The release happens three blocks
     * above the target, but the vanilla attack gate is three blocks of hitbox
     * reach; a bot needs roughly four ticks of freefall to satisfy both the
     * 1.5-block mace floor and the reach gate.
     */
    public static final int SMASH_HOLD_TICKS = 12;
    /**
     * Hard ceiling on the smash hold. After {@link #SMASH_HOLD_TICKS} the
     * phase only continues while a known gate (charge or hurt window) is
     * expected to clear shortly; this bound stops a loiter when it never does.
     */
    public static final int SMASH_MAX_HOLD = 30;
    /**
     * Attack charge required before the smash swing. The mace attack speed is
     * 0.6 (about 33 ticks to full charge); swinging early scales the base
     * damage down. The smash bonus itself does not wait for the charge, so the
     * gate is what makes the dive worth its fall distance.
     */
    /**
     * The smash bonus comes from the fall, not the swing charge, and a dive
     * only lasts a handful of ticks: recorded dives failed the charge gate
     * far more than any other, with zero slams issued. Any charge swings.
     */
    public static final float SMASH_MIN_CHARGE = 0.10f;
    /** Recovery gives up and lands after this many ticks. */
    public static final int RECOVERY_TIMEOUT = 40;
    /** Extra climb aim above the bot, in blocks. */
    private static final double CLIMB_AIM_RISE = 20.0;
    /** Target must be this much higher before the pearl-up opener is worth it. */
    /** The pearl opener also fires when the target is this far below. */
    private static final double PEARL_UP_MAX_DROP = 2.0;
    /** Horizontal range of the pearl-up opener. */
    private static final double PEARL_UP_RANGE = 12.0;
    /** Aim point, in blocks above the bot, for the straight-up pearl. */
    private static final double PEARL_UP_AIM_RISE = 30.0;
    /** One-shot backoff so the opener cannot drain the pearl stack. */
    // Short: the 60-tick version locked the whole mace controller after one
    // pearl-up, so the bot stopped macing for three seconds.
    private static final int PEARL_UP_COOLDOWN = 20;
    /** Recovery rocket fires when this close to the target's altitude. */
    private static final double RECOVERY_ROCKET_HEIGHT = 6.0;
    /** Horizontal look-ahead used for the recovery glide. */
    private static final double RECOVERY_AIM_FORWARD = 12.0;
    /** Estimated dive closing speed in blocks per tick, for target lead. */
    private static final double DIVE_LEAD_SPEED = 1.2;
    /** Upper bound on lead ticks, so a fast strafe cannot over-lead. */
    private static final int MAX_LEAD_TICKS = 20;
    /**
     * The release check runs one tick before the unequip is applied, and the
     * glider still counts as deployed during the swap tick, so the freefall
     * that feeds the smash only starts on the tick after that. Without this
     * lead the bot releases around 1.4 blocks, the target's hitbox catches it,
     * and the fall never reaches the 1.5-block mace floor. Two ticks of live
     * vertical velocity predict that wasted descent.
     */
    private static final double RELEASE_LEAD_TICKS = 2.0;
    /** Extra release height so the smash still has fall left after the hitbox. */
    private static final double RELEASE_MARGIN = 2.0;
    /** Ticks of target motion to lead when aiming a smash. */
    private static final double SMASH_LEAD_TICKS = 2.0;

    /** Doorway between "glide at them" and "climb and dive". */
    private static final double TRAVEL_AIM_RISE = 2.0;

    private MaceSolver() {}

    /**
     * Solves one tick.
     *
     * @param facts        primitive snapshot
     * @param phase        phase held by the controller
     * @param phaseTicks   ticks spent in {@code phase}, starting at zero
     * @param difficulty   tier applied to overshoot, release height and cooldown
     * @param rechainRoll  stable roll for this rechain window, decided by the controller
     * @return the plan the controller should apply this tick
     */
    public static MacePlan solve(MaceFacts facts,
                                 MacePhase phase,
                                 int phaseTicks,
                                 MaceDifficulty difficulty,
                                 boolean rechainRoll) {
        if (facts == null) return MacePlan.IDLE;
        MacePhase current = phase == null ? MacePhase.IDLE : phase;
        int ticks = Math.max(0, phaseTicks);
        MaceDifficulty tier = difficulty == null ? MaceDifficulty.PERFECT : difficulty;

        // A vanished target or an unloaded chunk must never keep a dive alive.
        if (!facts.targetValid() || !facts.targetChunkLoaded()) {
            return abandon(facts, current, ticks, tier);
        }
        if (!facts.hasMace()) {
            return facts.airborne() ? recovery(facts, 0, tier) : MacePlan.IDLE;
        }
        if (facts.cooldownTicks() > 0 && current != MacePhase.RECHAINING) {
            return current.isAirborne() ? recovery(facts, 0, tier) : MacePlan.IDLE;
        }

        return switch (current) {
            case IDLE -> idle(facts, tier);
            case EQUIPPING -> equipping(facts, ticks, tier);
            case LAUNCHING -> launching(facts, ticks, tier);
            case CLIMBING -> climbing(facts, ticks, tier);
            case TRAVELING -> traveling(facts, ticks, tier);
            case APEX_UNEQUIP -> apexUnequip(facts, ticks, tier);
            case APEX_REEQUIP -> apexReequip(facts, ticks, tier);
            case DIVING -> diving(facts, ticks, tier);
            case UNEQUIPPING -> unequipping(facts, ticks, tier);
            case SMASHING -> smashing(facts, ticks, tier);
            case BOUNCING -> bouncing(facts, ticks, tier);
            case RECOVERY -> recovery(facts, ticks, tier);
            case RECHAINING -> rechain(facts, tier, rechainRoll);
        };
    }

    // ── Phase rows ──────────────────────────────────────────────────────

    private static MacePlan idle(MaceFacts f, MaceDifficulty tier) {
        if (f.cooldownTicks() > 0) return MacePlan.IDLE;

        // Already falling on top of a target: take the free smash.
        if (!f.onGround()
                && f.fallDistance() >= MIN_FALL
                && f.targetDistance() <= ELYTRA_SMASH_RANGE) {
            return smashAim(f).selectMace().forward().build();
        }

        // A far target the decision engine chose to chase: cruise on the wings
        // until the dive band is worth entering.
        if (f.travelIntent()
                && elytraReady(f)
                && f.targetHorizontalDistance() > ELYTRA_TRIGGER_RANGE) {
            return atTarget(f, MacePhase.TRAVELING).build();
        }

        // A deployed glider can start the ladder from wherever it is.
        if (f.gliding() && elytraReady(f)) {
            return atTarget(f, MacePhase.CLIMBING).startGlide().forward().build();
        }

        double horizontal = f.targetHorizontalDistance();
        // Height opener FIRST: pearl straight up, then a wind charge on the
        // same aim, so the bot is above the target and can dive onto it.
        // It must run before the elytra trigger - a kit with wings satisfies
        // that trigger every tick and would make this branch unreachable in
        // exactly the kit where the human uses the move. Eligible when the
        // target is not far below, not only far above: the point is to gain
        // height for the slam. One-shot: the cooldown keeps it from burning
        // the whole pearl stack.
        // Not gated on being grounded: the bot spends most of a fight in the
        // air, and a pearl plus a wind charge work from there too - requiring
        // onGround made the move nearly unreachable.
        if (f.hasPearl() && f.pearlSlot() >= 0
                && f.hasWindCharge() && f.windChargeSlot() >= 0
                && f.targetValid()
                && f.targetY() > f.selfY() - PEARL_UP_MAX_DROP
                && horizontal <= PEARL_UP_RANGE) {
            return MacePlan.builder(MacePhase.IDLE)
                    .pearl()
                    .windCharge()
                    .aim(f.selfX(), f.selfY() + PEARL_UP_AIM_RISE, f.selfZ())
                    .cooldown(PEARL_UP_COOLDOWN)
                    .build();
        }
        // Wind-charge lift, before the elytra trigger: jump and fire the
        // charge straight down at the feet. Recordings showed bots holding a
        // wind charge for a single tick in a whole fight - the elytra trigger
        // always won first, so the charge never fired.
        if (f.onGround()
                && f.hasWindCharge()
                && f.windChargeSlot() >= 0
                && horizontal <= GROUND_TRIGGER_RANGE) {
            return MacePlan.builder(MacePhase.LAUNCHING)
                    .jump()
                    .windCharge()
                    .aim(f.selfX(), f.selfY() - 10.0, f.selfZ())
                    .build();
        }

        if (f.onGround()
                && elytraReady(f)
                && horizontal >= BAND_MIN
                && horizontal <= ELYTRA_TRIGGER_RANGE) {
            return atTarget(f, MacePhase.EQUIPPING).build();
        }

        return MacePlan.IDLE;
    }

    private static MacePlan equipping(MaceFacts f, int ticks, MaceDifficulty tier) {
        // A target that closed inside melee range turns the takeoff into free
        // hits while the bot climbs. Hand the fight back to the melee pass and
        // put the chestplate back on.
        if (f.onGround() && f.targetHorizontalDistance() < BAND_MIN) {
            MacePlan.Builder bail = MacePlan.builder(MacePhase.IDLE);
            if (f.elytraEquipped()) bail.unequip();
            return bail.build();
        }
        if (!f.elytraEquipped()) {
            if (f.elytraSlot() < 0) return MacePlan.IDLE;
            if (ticks > 20) return MacePlan.IDLE;
            MacePlan.Builder retry = atTarget(f, MacePhase.EQUIPPING);
            if (ticks % ELYTRA_EQUIP_SETTLE == 0) retry.equip();
            return retry.build();
        }
        if (ticks < ELYTRA_EQUIP_SETTLE) {
            return atTarget(f, MacePhase.EQUIPPING).build();
        }
        return atTarget(f, MacePhase.LAUNCHING).build();
    }

    private static MacePlan launching(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (elytraReady(f) && f.elytraEquipped()) {
            if (f.onGround() && f.targetHorizontalDistance() < BAND_MIN) {
                return MacePlan.builder(MacePhase.IDLE).unequip().build();
            }
            if (f.gliding()) {
                return atTarget(f, MacePhase.CLIMBING).startGlide().forward().build();
            }
            if (f.onGround()) {
                if (ticks > 20) {
                    return MacePlan.builder(MacePhase.IDLE)
                            .cooldown(tier.cooldownTicks()).build();
                }
                MacePlan.Builder jump = atTarget(f, MacePhase.LAUNCHING).forward();
                if (ticks == 0) jump.jump();
                return jump.build();
            }
            return atTarget(f, MacePhase.CLIMBING).startGlide().forward().build();
        }

        if (!f.hasWindCharge() || f.windChargeSlot() < 0) {
            return f.hasElytra() ? atTarget(f, MacePhase.EQUIPPING).build() : MacePlan.IDLE;
        }
        if (ticks == 0) {
            // Look at the feet so the charge blasts the bot upward.
            return MacePlan.builder(MacePhase.LAUNCHING)
                    .aim(f.selfX(), f.selfY() - 10.0, f.selfZ())
                    .jump()
                    .windCharge()
                    .build();
        }
        return atTarget(f, MacePhase.CLIMBING).selectMace().forward().build();
    }

    private static MacePlan climbing(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (elytraReady(f)) {
            if (!f.elytraEquipped()) {
                // The chest swap was lost; put the wings back before gliding.
                return atTarget(f, MacePhase.EQUIPPING).equip().build();
            }
            if (f.onGround()) {
                return MacePlan.builder(MacePhase.RECHAINING)
                        .cooldown(tier.cooldownTicks()).build();
            }
            if (!f.gliding()) {
                if (ticks > GLIDE_START_TICKS) {
                    // Wings refuse to deploy. A wind charge at the feet still
                    // provides lift and keeps the opener alive instead of
                    // handing the fight back empty.
                    if (ticks == GLIDE_START_TICKS + 1
                            && f.hasWindCharge() && f.windChargeSlot() >= 0) {
                        return MacePlan.builder(MacePhase.CLIMBING)
                                .aim(f.selfX(), f.selfY() - 10.0, f.selfZ())
                                .windCharge()
                                .build();
                    }
                    return MacePlan.builder(MacePhase.IDLE)
                            .cooldown(RECHAIN_BACKOFF).build();
                }
                return atTarget(f, MacePhase.CLIMBING).startGlide().forward().build();
            }
            double ceiling = f.targetY() + ELYTRA_TARGET_HEIGHT + tier.overshootHeight();
            if (f.selfY() >= ceiling) {
                return atTarget(f, MacePhase.APEX_UNEQUIP).build();
            }
            if (ticks > ELYTRA_MAX_PHASE) {
                return recovery(f, 0, tier);
            }
            MacePlan.Builder climb = climbAim(f, MacePhase.CLIMBING);
            if (f.hasFirework()
                    && f.fireworkSlot() >= 0
                    && ticks >= 2
                    && (ticks - 2) % FIREWORK_INTERVAL == 0) {
                climb.firework();
            }
            return climb.build();
        }

        // Ground launch: the wind charge has already fired, now fall on them.
        if (f.onGround() && ticks > 5) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(GROUND_COOLDOWN).build();
        }
        if (!f.onGround()
                && f.fallDistance() >= MIN_FALL
                && f.targetDistance() <= ELYTRA_SMASH_RANGE) {
            return smashAim(f).selectMace().forward().build();
        }
        // Rocketless chain: the wind charge opens the lift and a pearl at the
        // apex closes the horizontal gap. The wind burst must not be repeated
        // during the descent: thrown downward it hits the target below and
        // resets their hurt window, which is exactly the gate the smash needs.
        if (ticks == PEARL_THROW_TICK
                && pearlClosesGap(f)
                && f.heightAboveTarget() >= ELYTRA_UNEQUIP_HEIGHT
                && f.heightAboveTarget() < ELYTRA_TARGET_HEIGHT) {
            return atTarget(f, MacePhase.CLIMBING).pearl().forward().build();
        }
        if (ticks > GROUND_MAX_AIRBORNE) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(GROUND_COOLDOWN).build();
        }
        return atTarget(f, MacePhase.CLIMBING).selectMace().forward().build();
    }

    private static MacePlan traveling(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (!elytraReady(f)) {
            // The wings or the rockets are gone; nothing left to cruise on.
            return f.onGround() ? MacePlan.IDLE : recovery(f, 0, tier);
        }

        if (f.onGround()) {
            // Consecutive ground ticks, not phase ticks: a cruise that took
            // off and landed again must be able to jump back into the air.
            if (f.groundTicks() > TRAVEL_GROUND_TIMEOUT) {
                return MacePlan.builder(MacePhase.RECHAINING)
                        .cooldown(RECHAIN_BACKOFF).build();
            }
            MacePlan.Builder takeoff = atTarget(f, MacePhase.TRAVELING).forward();
            if (f.elytraEquipped()) {
                takeoff.jump();
            } else if (ticks % ELYTRA_EQUIP_SETTLE == 0) {
                takeoff.equip();
            }
            return takeoff.build();
        }

        if (!f.elytraEquipped()) {
            MacePlan.Builder equip = atTarget(f, MacePhase.TRAVELING);
            if (ticks % ELYTRA_EQUIP_SETTLE == 0) equip.equip();
            if (ticks > TRAVEL_TIMEOUT) return recovery(f, 0, tier);
            return equip.build();
        }

        if (!f.gliding()) {
            return atTarget(f, MacePhase.TRAVELING).startGlide().forward().build();
        }

        if (f.targetHorizontalDistance() <= TRAVEL_HANDOFF_RANGE) {
            // Close enough for the real opener; CLIMBING owns the ceiling.
            return atTarget(f, MacePhase.CLIMBING).forward().build();
        }

        if (ticks > TRAVEL_TIMEOUT) {
            return recovery(f, 0, tier);
        }

        MacePlan.Builder cruise = leadAim(f, MacePhase.TRAVELING, TRAVEL_AIM_RISE).forward();
        if (f.hasFirework()
                && f.fireworkSlot() >= 0
                && ticks >= 2
                && (ticks - 2) % FIREWORK_INTERVAL == 0) {
            cruise.firework();
        }
        return cruise.build();
    }

    private static MacePlan apexUnequip(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(tier.cooldownTicks()).build();
        }
        MacePlan.Builder plan = atTarget(f, MacePhase.APEX_REEQUIP).forward();
        if (ticks == 0) {
            if (f.gliding()) plan.stopGlide();
            if (f.elytraEquipped()) plan.unequip();
        }
        return plan.build();
    }

    private static MacePlan apexReequip(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(tier.cooldownTicks()).build();
        }
        if (!f.elytraEquipped()) {
            if (f.elytraSlot() < 0) return recovery(f, 0, tier);
            MacePlan.Builder equip = atTarget(f, MacePhase.APEX_REEQUIP);
            if (ticks == 0) equip.equip();
            if (ticks > 10) return recovery(f, 0, tier);
            return equip.build();
        }
        return leadAim(f, MacePhase.DIVING).build();
    }

    private static MacePlan diving(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(tier.cooldownTicks()).build();
        }
        if (!f.elytraEquipped()) {
            return atTarget(f, MacePhase.DIVING).equip().build();
        }
        if (!f.gliding()) {
            if (ticks > GLIDE_START_TICKS) {
                return MacePlan.builder(MacePhase.IDLE)
                        .cooldown(RECHAIN_BACKOFF).build();
            }
            return leadAim(f, MacePhase.DIVING).startGlide().forward().build();
        }

        // "Late unequip" is the tier's height error below the ideal three
        // blocks. Clamp at the mace floor so even a sloppy dive still has a
        // legal swing; the risk is that it lands before the window opens.
        // One extra block of margin: recorded dives were already grounded
        // during SMASHING because the release height left no fall left over
        // after the target's hitbox top.
        double releaseHeight = Math.max(MIN_FALL + 1.0,
                ELYTRA_UNEQUIP_HEIGHT + RELEASE_MARGIN - tier.lateUnequipBlocks());
        // The unequip is applied one tick after this decision, and the wings
        // still count as deployed during the swap tick, so the freefall that
        // feeds the smash only starts two ticks from now. Projecting the live
        // vertical velocity into the check releases at the researched height
        // instead of roughly a block and a half below it. A landed smash needs
        // the full 1.5-block mace floor before the target's hitbox catches the
        // drop; without this the fall stalls around 1.3 and the swing is never
        // legal.
        double projectedHeight = f.heightAboveTarget()
                + f.selfVelocityY() * RELEASE_LEAD_TICKS;
        // Hold the glide until the target is inside swing reach horizontally.
        // Releasing at the old eight-block radius turned the dive into a
        // loiter: the bot dropped onto open air and the swing never opened.
        if (f.heightAboveTarget() > 0.0
                && projectedHeight <= releaseHeight
                && f.targetHorizontalDistance() <= SMASH_ATTACK_RANGE) {
            return leadAim(f, MacePhase.UNEQUIPPING).build();
        }
        if (ticks > ELYTRA_MAX_PHASE) {
            return recovery(f, 0, tier);
        }
        return leadAim(f, MacePhase.DIVING).forward().build();
    }

    private static MacePlan unequipping(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(tier.cooldownTicks()).build();
        }
        MacePlan.Builder plan = smashAim(f).selectMace().forward();
        if (ticks == 0) {
            if (f.gliding()) plan.stopGlide();
            if (f.elytraEquipped()) plan.unequip();
        }
        return plan.build();
    }

    private static MacePlan smashing(MaceFacts f, int ticks, MaceDifficulty tier) {
        MacePlan.Builder plan = smashAim(f).selectMace().forward();
        // A swing into the target's hurt window is discarded by vanilla, and
        // this phase only queues one attack. Waiting a few ticks can still
        // land before the hold expires; swinging early cannot.
        boolean windowOpen = DamageWindowSolver.windowOpen(f.targetRegenTicks());
        boolean charged = f.attackCooldown() >= SMASH_MIN_CHARGE;
        // Landed: the smash is over - the swing must never fire after the
        // fall has ended or the slam bonus is gone and the hit is a residue.
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING).build();
        }
        // Wind Burst launches the bot upward right after a smash: hold the
        // bounce with the mace out and the wings off until the apex, then
        // chain another slam instead of falling into the ground backoff.
        if (f.selfVelocityY() > WIND_BURST_BOUNCE_VELOCITY) {
            return atTarget(f, MacePhase.BOUNCING)
                    .selectMace().forward().cooldown(0).build();
        }
        if (!f.onGround()
                && !f.gliding()
                && !f.slowFalling()
                && f.fallDistance() >= MIN_FALL
                && f.targetReach() <= SMASH_ATTACK_RANGE
                && charged) {
            // No hurt-window gate: a smash outdamages whatever hit came before
            // it, so vanilla accepts it inside the window - recorded dives
            // skipped the slam while the window was open for nothing.
            plan.attack();
        }

        if (ticks >= SMASH_HOLD_TICKS) {
            // Hold on only while a known gate can still clear: the charge is
            // filling or the hurt window is closing. A failed reach/fall gate
            // is not fixed by waiting.
            boolean worthHolding = !f.onGround()
                    && !f.gliding()
                    && !f.slowFalling()
                    && f.fallDistance() >= MIN_FALL
                    && f.targetReach() <= SMASH_ATTACK_RANGE
                    && (!charged || !windowOpen);
            if (f.onGround()) {
                return MacePlan.builder(MacePhase.RECHAINING)
                        .cooldown(recoveryCooldown(f, tier)).build();
            }
            if (!worthHolding || ticks >= SMASH_MAX_HOLD) {
                return recovery(f, ticks, tier);
            }
        }
        return plan.build();
    }

    private static MacePlan bouncing(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING).build();
        }
        if (ticks < BOUNCE_MAX_TICKS && f.selfVelocityY() > 0.0) {
            MacePlan.Builder hold = atTarget(f, MacePhase.BOUNCING)
                    .selectMace().forward().cooldown(0);
            if (f.gliding()) {
                hold.stopGlide();
            }
            if (f.elytraEquipped()) {
                hold.unequip();
            }
            return hold.build();
        }
        if (elytraReady(f)) {
            return atTarget(f, MacePhase.EQUIPPING).equip().cooldown(0).build();
        }
        if (f.fallDistance() >= MIN_FALL && f.targetDistance() <= ELYTRA_SMASH_RANGE) {
            return atTarget(f, MacePhase.SMASHING).selectMace().forward().cooldown(0).build();
        }
        return atTarget(f, MacePhase.CLIMBING).selectMace().forward().cooldown(0).build();
    }

    private static MacePlan recovery(MaceFacts f, int ticks, MaceDifficulty tier) {
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(recoveryCooldown(f, tier)).build();
        }
        if (!f.elytraEquipped() && (!f.hasElytra() || f.elytraSlot() < 0)) {
            // Nothing to glide on; release the mace loop so defense can clutch.
            return MacePlan.IDLE;
        }

        MacePlan.Builder plan = MacePlan.builder(MacePhase.RECOVERY);
        if (!f.elytraEquipped()) {
            // Retry the chest swap; the first one can fail if the slot moved.
            if (ticks % ELYTRA_EQUIP_SETTLE == 0) plan.equip();
        } else if (!f.gliding()) {
            plan.startGlide();
        }
        if (f.elytraEquipped() || f.gliding()) {
            plan.aim(
                    f.selfX() - Math.sin(Math.toRadians(f.selfYaw())) * RECOVERY_AIM_FORWARD,
                    f.selfY() - 4.0,
                    f.selfZ() + Math.cos(Math.toRadians(f.selfYaw())) * RECOVERY_AIM_FORWARD)
                    .forward();
            if (f.hasFirework()
                    && f.fireworkSlot() >= 0
                    && f.selfY() - f.targetY() < RECOVERY_ROCKET_HEIGHT
                    && ticks >= 2
                    && ticks % FIREWORK_INTERVAL == 0) {
                plan.firework();
            }
        }
        if (ticks > RECOVERY_TIMEOUT) {
            return MacePlan.builder(MacePhase.RECHAINING)
                    .cooldown(recoveryCooldown(f, tier)).build();
        }
        return plan.build();
    }

    private static MacePlan rechain(MaceFacts f, MaceDifficulty tier, boolean rechainRoll) {
        if (f.cooldownTicks() > 0) {
            return MacePlan.builder(MacePhase.RECHAINING).build();
        }
        if (rechainRoll) {
            if (elytraReady(f) && f.elytraSlot() >= 0) {
                return atTarget(f, MacePhase.EQUIPPING).build();
            }
            if (f.onGround()
                    && f.hasWindCharge()
                    && f.windChargeSlot() >= 0
                    && f.targetHorizontalDistance() <= GROUND_TRIGGER_RANGE) {
                return atTarget(f, MacePhase.LAUNCHING).build();
            }
        }
        // A failed roll parks the opener; otherwise it would restart next tick.
        return MacePlan.builder(MacePhase.IDLE).cooldown(RECHAIN_BACKOFF).build();
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private static MacePlan abandon(MaceFacts f, MacePhase phase, int ticks, MaceDifficulty tier) {
        if (phase == MacePhase.IDLE || phase == MacePhase.RECHAINING) {
            return MacePlan.IDLE;
        }
        if (phase == MacePhase.EQUIPPING) {
            return MacePlan.IDLE;
        }
        if (phase == MacePhase.RECOVERY) {
            return recovery(f, ticks, tier);
        }
        if (f.onGround()) {
            return MacePlan.builder(MacePhase.IDLE)
                    .cooldown(recoveryCooldown(f, tier)).build();
        }
        // Phase entry resets the controller's phase tick, so recovery starts
        // its own timeout window at zero.
        return recovery(f, 0, tier);
    }

    private static boolean elytraReady(MaceFacts f) {
        return f.hasElytra()
                && f.hasFirework()
                && f.fireworkSlot() >= 0
                && f.elytraSlot() >= 0;
    }

    /**
     * The apex pearl is a gap closer: it lands on the ground path to the
     * target's feet and teleports the bot down. Inside swing reach the smash
     * is already available, so throwing it only cancels the aerial window.
     * Reach is measured the same way the smash gate measures it: a bot five
     * blocks up is outside reach even when it is directly over the target.
     */
    private static boolean pearlClosesGap(MaceFacts f) {
        return f.hasPearl()
                && f.pearlSlot() >= 0
                && f.targetReach() > SMASH_ATTACK_RANGE;
    }

    private static int recoveryCooldown(MaceFacts f, MaceDifficulty tier) {
        return elytraReady(f) ? tier.cooldownTicks() : GROUND_COOLDOWN;
    }

    private static MacePlan.Builder atTarget(MaceFacts f, MacePhase phase) {
        return MacePlan.builder(phase)
                .aim(f.targetX(), f.targetY(), f.targetZ());
    }

    private static MacePlan.Builder smashAim(MaceFacts f) {
        // Aim at the hitbox centre and LEAD the target: the swing is judged a
        // couple of ticks after the aim is set, and against a moving opponent
        // the current position is already behind. Recorded elytra maces swung
        // at where the target was, not where it would be.
        return MacePlan.builder(MacePhase.SMASHING)
                .aim(f.targetX() + f.targetVelocityX() * SMASH_LEAD_TICKS,
                        f.targetY() + f.targetHeight() * 0.5 + f.targetVelocityY() * SMASH_LEAD_TICKS,
                        f.targetZ() + f.targetVelocityZ() * SMASH_LEAD_TICKS);
    }

    private static MacePlan.Builder climbAim(MaceFacts f, MacePhase phase) {
        double dx = f.targetX() - f.selfX();
        double dz = f.targetZ() - f.selfZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double ax;
        double az;
        if (horizontal < 1.0e-6) {
            ax = f.selfX() - Math.sin(Math.toRadians(f.selfYaw())) * 10.0;
            az = f.selfZ() + Math.cos(Math.toRadians(f.selfYaw())) * 10.0;
        } else {
            ax = f.selfX() + dx / horizontal * 10.0;
            az = f.selfZ() + dz / horizontal * 10.0;
        }
        return MacePlan.builder(phase)
                .aim(ax, f.selfY() + CLIMB_AIM_RISE, az)
                .forward();
    }

    private static MacePlan.Builder leadAim(MaceFacts f, MacePhase phase) {
        return leadAim(f, phase, 0.0);
    }

    private static MacePlan.Builder leadAim(MaceFacts f, MacePhase phase, double rise) {
        int leadTicks = (int) Math.min(MAX_LEAD_TICKS,
                Math.max(0.0, f.targetHorizontalDistance() / DIVE_LEAD_SPEED));
        double leadX = f.targetX() + f.targetVelocityX() * leadTicks;
        double leadY = f.targetY() + f.targetVelocityY() * leadTicks + rise;
        double leadZ = f.targetZ() + f.targetVelocityZ() * leadTicks;
        return MacePlan.builder(phase).aim(leadX, leadY, leadZ);
    }
}
