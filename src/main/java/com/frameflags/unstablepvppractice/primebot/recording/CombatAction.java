package com.frameflags.unstablepvppractice.primebot.recording;

/**
 * One tick of input and one-shot actions, in the actuator's own vocabulary.
 *
 * <p>This is what the dataset labels a sample with. The seven input flags are
 * the vanilla {@code PlayerInput} booleans the bot wrote; the one-shot flags
 * are the action categories the actuator actually drained. A model trained on
 * this record learns the same interface the rule brain uses, so no translation
 * layer is needed at inference time.
 *
 * <p>Pure by design: no Minecraft imports. The bridge fills the record.
 */
public record CombatAction(
        boolean forward,
        boolean backward,
        boolean left,
        boolean right,
        boolean jump,
        boolean sneak,
        boolean sprint,
        boolean attack,
        boolean use,
        boolean release,
        boolean clearUse,
        boolean swing,
        boolean inventory,
        boolean glide,
        int hotbarSlot) {

    public static final CombatAction NONE = new CombatAction(
            false, false, false, false, false, false, false,
            false, false, false, false, false, false, false, -1);

    public CombatAction {
        if (hotbarSlot < -1 || hotbarSlot > 8) {
            throw new IllegalArgumentException(
                    "hotbarSlot must be -1 or 0..8, got " + hotbarSlot);
        }
    }

    /**
     * Packs the whole record into a long for the replay checksum.
     *
     * <p>Bit layout: input flags 0-6, one-shot flags 8-14, hotbar slot + 1 in
     * bits 16-23. The gap at bit 7 is intentional so input and one-shot flags
     * do not share a byte boundary; it makes a hex dump readable.
     */
    public long bits() {
        long bits = 0L;
        if (forward) bits |= 1L;
        if (backward) bits |= 1L << 1;
        if (left) bits |= 1L << 2;
        if (right) bits |= 1L << 3;
        if (jump) bits |= 1L << 4;
        if (sneak) bits |= 1L << 5;
        if (sprint) bits |= 1L << 6;
        if (attack) bits |= 1L << 8;
        if (use) bits |= 1L << 9;
        if (release) bits |= 1L << 10;
        if (clearUse) bits |= 1L << 11;
        if (swing) bits |= 1L << 12;
        if (inventory) bits |= 1L << 13;
        if (glide) bits |= 1L << 14;
        bits |= ((long) (hotbarSlot + 1)) << 16;
        return bits;
    }

    /** Mutable accumulator used by the actuator and the human-event bridge. */
    public static final class Builder {
        private boolean attack;
        private boolean use;
        private boolean release;
        private boolean clearUse;
        private boolean swing;
        private boolean inventory;
        private boolean glide;
        private int hotbarSlot = -1;

        public Builder attack() {
            this.attack = true;
            return this;
        }

        public Builder use() {
            this.use = true;
            return this;
        }

        public Builder release() {
            this.release = true;
            return this;
        }

        public Builder clearUse() {
            this.clearUse = true;
            return this;
        }

        public Builder swing() {
            this.swing = true;
            return this;
        }

        public Builder inventory() {
            this.inventory = true;
            return this;
        }

        public Builder glide() {
            this.glide = true;
            return this;
        }

        public Builder hotbarSlot(int slot) {
            if (slot < 0 || slot > 8) {
                throw new IllegalArgumentException("hotbar slot must be 0..8, got " + slot);
            }
            this.hotbarSlot = slot;
            return this;
        }

        public CombatAction build(boolean forward, boolean backward, boolean left,
                                  boolean right, boolean jump, boolean sneak,
                                  boolean sprint) {
            return new CombatAction(forward, backward, left, right, jump, sneak,
                    sprint, attack, use, release, clearUse, swing, inventory,
                    glide, hotbarSlot);
        }
    }
}
