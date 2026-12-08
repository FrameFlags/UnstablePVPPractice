package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * Immutable, primitive-only snapshot of everything the melee footwork solver
 * needs for one tick.
 *
 * <p>Pure data: no Minecraft handles. {@code MeleeController} fills it from the
 * live entity and four block probes; unit tests build it by hand.
 *
 * @param distance       distance to the target in blocks, same value the rhythm solver used
 * @param targetBlocking the target's live guard is up; orbiting a turtle only delays the break.
 *                       Read from the entity, not the perception snapshot: a one-tick stale
 *                       flag let the bot strafe on the tick the shield came up, which shifted
 *                       the axe timing and produced a blocked swing
 * @param onGround       whether the bot stands on ground; only the combo-break jump reads it
 * @param hurtTicks      the engine's hurt marker ({@code hurtTime}); vanilla sets 10 on damage
 * @param wallBehind     a solid block sits one step behind the bot
 * @param wallLeft       a solid block sits one step to the bot's left
 * @param wallRight      a solid block sits one step to the bot's right
 * @param ceilingBlocked a solid block sits in the first cell above the bot's head
 * @param phaseTicks     engaged-tick clock; drives the deterministic strafe direction
 * @param rhythmForward  the rhythm solver's spacing request for this tick
 */
public record MeleeFootworkFacts(
    double distance,
    boolean targetBlocking,
    boolean onGround,
    int hurtTicks,
    boolean wallBehind,
    boolean wallLeft,
    boolean wallRight,
    boolean ceilingBlocked,
    int phaseTicks,
    float rhythmForward
) {
    public MeleeFootworkFacts {
        if (distance < 0.0) distance = 0.0;
        if (hurtTicks < 0) hurtTicks = 0;
        if (phaseTicks < 0) phaseTicks = 0;
        rhythmForward = Math.clamp(rhythmForward, -1.0f, 1.0f);
    }
}
