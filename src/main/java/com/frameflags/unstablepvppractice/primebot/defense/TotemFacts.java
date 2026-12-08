package com.frameflags.unstablepvppractice.primebot.defense;

/**
 * Immutable, primitive-only snapshot for one offhand totem decision.
 *
 * @param offhandEmpty          the offhand slot holds nothing
 * @param offhandDeathProtection the offhand item prevents one lethal hit
 * @param offhandShield         the offhand item blocks damage
 * @param totemSlot             main inventory slot holding a death-protection
 *                              item, {@code -1} when the inventory has none
 */
public record TotemFacts(
    boolean offhandEmpty,
    boolean offhandDeathProtection,
    boolean offhandShield,
    int totemSlot
) {
    public TotemFacts {
        if (totemSlot < -1 || totemSlot > 35) {
            throw new IllegalArgumentException(
                    "Totem slot must be -1 or a main inventory slot [0, 35], but was " + totemSlot);
        }
    }

    public boolean hasCarriedTotem() {
        return totemSlot >= 0;
    }
}
