package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Immutable, primitive-only snapshot for one consumable decision.
 *
 * @param intentConsume the decision engine's plan is sustain; eating still
 *                      waits for it, but the cornered splash below does not
 * @param health        current health
 * @param foodLevel     current food bar
 * @param hasHealItem   an edible heal/buff item is tracked
 * @param healSlot      hotbar slot holding it, {@code -1} when absent
 * @param hasSplashHeal a throwable heal is tracked (splash potion)
 * @param splashSlot    main-inventory slot (0..35) holding it, {@code -1}
 *                      when absent; the controller stages backpack hits onto
 *                      the quick bar
 * @param usingItem     the engine reports an active consumable use
 * @param threatDistance distance to the hostile target; {@code MAX_VALUE} when alone
 * @param cooldownTicks remaining post-meal cooldown
 */
public record ConsumeFacts(
    boolean intentConsume,
    float health,
    int foodLevel,
    boolean hasHealItem,
    int healSlot,
    boolean hasSplashHeal,
    int splashSlot,
    boolean usingItem,
    double threatDistance,
    int cooldownTicks
) {
    public ConsumeFacts {
        if (cooldownTicks < 0) cooldownTicks = 0;
    }
}
