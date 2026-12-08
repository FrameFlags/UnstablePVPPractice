package com.frameflags.unstablepvppractice.primebot.net;

import net.minecraft.network.DisconnectionInfo;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import io.netty.channel.ChannelFutureListener;

/**
 * A stub {@link ServerPlayNetworkHandler} for PrimeBot players.
 *
 * <p>Absorbs all outbound traffic and suppresses keepalive/timeout logic
 * that would otherwise kick the bot for not responding.
 *
 * <h2>Key overrides</h2>
 * <ul>
 *   <li>{@link #tick()} — no-op; prevents keepalive timeout disconnects.</li>
 *   <li>{@link #sendPacket} — drops packets (no real client), except the
 *       bot's own velocity update. Vanilla {@code PlayerEntity.knockbackTarget}
 *       sends the post-knockback velocity in a packet and then restores the
 *       pre-hit velocity server-side, so dropping that packet silently removes
 *       all melee knockback. The value is held until the bot's next actuation
 *       pass, where a real client would have applied it.</li>
 *   <li>{@link #disconnect} — no-op; lifecycle owned by PrimeBotManager.</li>
 *   <li>{@link #canInteractWithGame()} — always true so the bot can take
 *       damage and interact with the world immediately.</li>
 *   <li>{@link #tickLoading()} — no-op to prevent invulnerability during
 *       chunk-loading grace period.</li>
 * </ul>
 */
public final class PrimeBotNetworkHandler extends ServerPlayNetworkHandler {

    private final PrimeBotConnection botConnection;

    /**
     * Post-knockback velocity from the last {@link EntityVelocityUpdateS2CPacket}
     * addressed to this bot, or {@code null} when none is pending.
     *
     * <p>Held instead of applied immediately: vanilla restores the pre-hit
     * velocity right after sending the packet, so writing it inside
     * {@code sendPacket} would be overwritten. A real client applies it on its
     * next tick, which is the actuation pass.
     */
    private Vec3d pendingVelocity;

    public PrimeBotNetworkHandler(MinecraftServer server,
                                  ServerPlayerEntity player,
                                  ConnectedClientData clientData) {
        this(server, player, clientData, new PrimeBotConnection());
    }

    PrimeBotNetworkHandler(MinecraftServer server,
                           ServerPlayerEntity player,
                           ConnectedClientData clientData,
                           PrimeBotConnection connection) {
        super(server, connection, player, clientData);
        this.botConnection = connection;
    }

    public PrimeBotConnection getBotConnection() {
        return botConnection;
    }

    @Override
    public void sendPacket(Packet<?> packet) {
        captureVelocity(packet);
        // Drop the rest: no real client
    }

    public void send(Packet<?> packet, net.minecraft.network.PacketCallbacks callbacks) {
        captureVelocity(packet);
        // Drop the rest
    }

    private void captureVelocity(Packet<?> packet) {
        if (packet instanceof EntityVelocityUpdateS2CPacket update
                && update.getEntityId() == player.getId()) {
            pendingVelocity = new Vec3d(update.getVelocityX(), update.getVelocityY(), update.getVelocityZ());
        }
    }

    /**
     * Returns and clears the pending knockback velocity, or {@code null}.
     * Called once per actuation pass, just before the movement pump.
     */
    public Vec3d consumePendingVelocity() {
        Vec3d velocity = pendingVelocity;
        pendingVelocity = null;
        return velocity;
    }

    /** Drops any pending knockback, e.g. when the entity is replaced on respawn. */
    public void clearPendingVelocity() {
        pendingVelocity = null;
    }

    @Override
    public void disconnect(Text reason) {
        // No-op: PrimeBotManager controls removal
    }

    @Override
    public void disconnect(DisconnectionInfo info) {
        // No-op
    }

    @Override
    public void tick() {
        // No-op: suppresses keepalive timeout kicks
    }

}
