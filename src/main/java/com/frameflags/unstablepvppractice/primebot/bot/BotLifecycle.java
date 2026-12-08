package com.frameflags.unstablepvppractice.primebot.bot;

/**
 * Explicit lifecycle states for a PrimeBot player entity.
 *
 * <pre>
 *   CREATING → INITIALIZED → CONNECTING → ACTIVE → DISCONNECTING → DESTROYED
 *                                            ↓
 *                                          DEAD → RESPAWNING → ACTIVE
 * </pre>
 *
 * <p>Only forward transitions are valid. A bot in {@link #DESTROYED} state
 * cannot be reused — create a new instance instead.
 */
public enum BotLifecycle {

    /** Instance allocated but entity/connection not yet created. */
    CREATING,

    /** ServerPlayerEntity and network handler created, not yet registered. */
    INITIALIZED,

    /** {@code PlayerManager.onPlayerConnect()} in progress. */
    CONNECTING,

    /** Fully connected and ticking. Minecraft owns the physics — NO manual {@code travel()} calls. */
    ACTIVE,

    /** The entity has died. Waiting for respawn or removal. */
    DEAD,

    /** Respawn in progress via {@code PlayerManager.respawnPlayer()}. */
    RESPAWNING,

    /** Removal in progress — entity being unregistered. */
    DISCONNECTING,

    /** Fully removed. Connection closed. Terminal state. */
    DESTROYED;

    public boolean isAlive() {
        return this == ACTIVE;
    }

    public boolean isTerminal() {
        return this == DESTROYED;
    }

    public boolean isInWorld() {
        return this == ACTIVE || this == CONNECTING;
    }
}
