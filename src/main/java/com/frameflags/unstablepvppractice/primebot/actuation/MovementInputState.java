package com.frameflags.unstablepvppractice.primebot.actuation;

import net.minecraft.server.network.ServerPlayerEntity;

import java.util.Objects;

/**
 * Mutable, deterministic actuation state holding the current active movement inputs
 * for a PrimeBot player.
 *
 * <p>Applied to {@link ServerPlayerEntity} every tick before world physics executes.
 */
public final class MovementInputState {

    private MovementIntent intent = MovementIntent.NONE;
    private boolean oneShotJump;
    private boolean oneShotDescend;

    public MovementInputState() {}

    /**
     * Sets the persistent continuous movement intent.
     */
    public void setIntent(MovementIntent intent) {
        this.intent = Objects.requireNonNull(intent, "intent");
    }

    public MovementIntent getIntent() {
        return intent;
    }

    /**
     * Requests a one-shot jump on the next tick.
     * Consumed and cleared immediately when applied to the entity.
     */
    public void requestJump() {
        this.oneShotJump = true;
    }

    public boolean hasOneShotJump() {
        return oneShotJump;
    }

    /** Drops a jump queued earlier in this tick by another controller. */
    public void cancelJump() {
        this.oneShotJump = false;
    }

    /**
     * Requests a deliberate dive on the next tick.
     *
     * <p>Vanilla's only swim-up control is the jumping flag, so a dive has to
     * outrank every jump input while the bot is in water or it just bobs at
     * the surface. Consumed like {@link #requestJump()}.
     */
    public void requestDescend() {
        this.oneShotDescend = true;
    }

    public boolean hasOneShotDescend() {
        return oneShotDescend;
    }

    /**
     * Resets all movement inputs to zero / idle.
     */
    public void reset() {
        this.intent = MovementIntent.NONE;
        this.oneShotJump = false;
        this.oneShotDescend = false;
    }

    /**
     * Writes the movement input state onto the {@link ServerPlayerEntity}.
     *
     * <p>This does NOT execute movement physics — it merely sets the speed multipliers
     * and flags that Minecraft's vanilla {@code tickMovement()} consumes.
     *
     * @param player the player entity to update
     */
    public void applyTo(ServerPlayerEntity player) {
        if (player == null || player.isRemoved()) return;

        // Set input speed multipliers consumed by LivingEntity.tickMovement() -> travel()
        player.forwardSpeed = intent.forward();
        player.sidewaysSpeed = intent.strafe();

        // Vanilla's only swim-up input is the jumping flag. Without it an idle
        // or fighting bot sinks and drowns, because navigation's alternating
        // pulse only runs while a route is active.
        boolean shouldJump = jumpInput(intent.jump(), oneShotJump,
                player.isTouchingWater(), oneShotDescend);
        player.setJumping(shouldJump);

        // Update sprint and sneak states
        if (player.isSprinting() != intent.sprint()) {
            player.setSprinting(intent.sprint());
        }
        if (player.isSneaking() != intent.sneak()) {
            player.setSneaking(intent.sneak());
        }

        // Update vanilla input state (1.21.1 API)
        player.updateInput(intent.strafe(), intent.forward(), shouldJump, intent.sneak());

        // One-shot jump and dive consumed
        this.oneShotJump = false;
        this.oneShotDescend = false;
    }

    /**
     * Resolves the vanilla jumping flag for one tick.
     *
     * @param inWater whether the bot is touching water this tick
     * @param descend whether a dive was requested this tick
     */
    static boolean jumpInput(boolean intentJump, boolean oneShotJump,
                             boolean inWater, boolean descend) {
        if (inWater && descend) return false;
        return intentJump || oneShotJump || inWater;
    }
}
