package com.frameflags.unstablepvppractice.primebot.combat;

/**
 * One tick of mace intent produced by {@link MaceSolver}.
 *
 * <p>The plan is an instruction set, not an action: the controller is free to
 * drop a firework because of a miss roll or to add aim jitter. The solver never
 * touches an entity.
 *
 * <p>{@code cooldownTicks} uses {@code -1} for "leave the current cooldown
 * alone". A non-negative value is applied when the controller enters the new
 * phase; that keeps the solver stateless while still letting a phase entry
 * start a cooldown exactly once.
 *
 * @param nextPhase          phase after this tick
 * @param equipElytra        swap the elytra into the chest slot
 * @param unequipElytra      swap the elytra back to its hotbar slot
 * @param startGliding       deploy the glider through the vanilla gate
 * @param stopGliding        stow the glider without touching the chest slot
 * @param useFirework        consume one rocket this tick
 * @param useWindCharge      consume one wind charge this tick
 * @param usePearl           throw one pearl this tick
 * @param selectMace         put the mace in the main hand
 * @param attack             perform one vanilla attack
 * @param jump               request one jump
 * @param forward            hold forward for this tick
 * @param aim                follow {@code aimX/Y/Z}
 * @param aimX               world X to look at
 * @param aimY               world Y to look at
 * @param aimZ               world Z to look at
 * @param cooldownTicks      cooldown to apply on entry, or -1 to keep
 */
public record MacePlan(
    MacePhase nextPhase,
    boolean equipElytra,
    boolean unequipElytra,
    boolean startGliding,
    boolean stopGliding,
    boolean useFirework,
    boolean useWindCharge,
    boolean usePearl,
    boolean selectMace,
    boolean attack,
    boolean jump,
    boolean forward,
    boolean aim,
    double aimX,
    double aimY,
    double aimZ,
    int cooldownTicks
) {

    /** No-op plan, also the idle default for a disengaged controller. */
    public static final MacePlan IDLE = builder(MacePhase.IDLE).build();

    public MacePlan {
        if (nextPhase == null) {
            throw new IllegalArgumentException("nextPhase");
        }
        if (cooldownTicks < -1) {
            throw new IllegalArgumentException("cooldownTicks must be -1 or non-negative");
        }
        if (!Double.isFinite(aimX) || !Double.isFinite(aimY) || !Double.isFinite(aimZ)) {
            throw new IllegalArgumentException("aim point must be finite");
        }
    }

    public static Builder builder(MacePhase phase) {
        return new Builder(phase);
    }

    /** True when this plan keeps the controller in the mace loop. */
    public boolean engaged() {
        return nextPhase != MacePhase.IDLE;
    }

    /**
     * Small mutable assembler. It exists only inside the solver's short
     * methods; the published value is always the immutable record.
     */
    public static final class Builder {
        private final MacePhase phase;
        private boolean equip;
        private boolean unequip;
        private boolean startGlide;
        private boolean stopGlide;
        private boolean firework;
        private boolean windCharge;
        private boolean pearl;
        private boolean selectMace;
        private boolean attack;
        private boolean jump;
        private boolean forward;
        private boolean aim;
        private double aimX;
        private double aimY;
        private double aimZ;
        private int cooldown = -1;

        private Builder(MacePhase phase) {
            this.phase = phase;
        }

        public Builder equip() {
            this.equip = true;
            return this;
        }

        public Builder unequip() {
            this.unequip = true;
            return this;
        }

        public Builder startGlide() {
            this.startGlide = true;
            return this;
        }

        public Builder stopGlide() {
            this.stopGlide = true;
            return this;
        }

        public Builder firework() {
            this.firework = true;
            return this;
        }

        public Builder windCharge() {
            this.windCharge = true;
            return this;
        }

        public Builder pearl() {
            this.pearl = true;
            return this;
        }

        public Builder selectMace() {
            this.selectMace = true;
            return this;
        }

        public Builder attack() {
            this.attack = true;
            return this;
        }

        public Builder jump() {
            this.jump = true;
            return this;
        }

        public Builder forward() {
            this.forward = true;
            return this;
        }

        public Builder aim(double x, double y, double z) {
            this.aim = true;
            this.aimX = x;
            this.aimY = y;
            this.aimZ = z;
            return this;
        }

        public Builder cooldown(int ticks) {
            this.cooldown = ticks;
            return this;
        }

        public MacePlan build() {
            return new MacePlan(phase, equip, unequip, startGlide, stopGlide,
                    firework, windCharge, pearl, selectMace, attack, jump, forward,
                    aim, aimX, aimY, aimZ, cooldown);
        }
    }
}
