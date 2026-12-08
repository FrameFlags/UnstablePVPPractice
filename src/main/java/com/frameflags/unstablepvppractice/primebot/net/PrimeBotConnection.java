package com.frameflags.unstablepvppractice.primebot.net;

import net.minecraft.network.ClientConnection;
import net.minecraft.network.DisconnectionInfo;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.NetworkState;
import net.minecraft.text.Text;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * A stub {@link ClientConnection} backed by Netty's {@link EmbeddedChannel}.
 *
 * <p>Provides the network plumbing that {@code ServerPlayNetworkHandler}
 * requires without a real socket or external client. ALL outbound packets
 * are silently discarded (counted for diagnostics) because there is no
 * real client to receive them — chunk data, entity updates, inventory
 * syncs, etc. The bot is driven entirely server-side.
 *
 * <h2>Why {@code NetworkSide.SERVERBOUND}?</h2>
 * <p>{@code ServerPlayNetworkHandler} sends <em>clientbound</em> packets
 * into the connection's outbound direction. {@code SERVERBOUND} matches
 * that expectation.</p>
 *
 * <h2>Why {@link EmbeddedChannel}?</h2>
 * <p>The parent {@code ClientConnection} extends
 * {@code ChannelInboundHandlerAdapter} and needs a live Netty channel for
 * its internal {@code channel} field. {@link #channelActive} must fire so
 * that field is set; otherwise any method touching it NPEs.</p>
 */
public final class PrimeBotConnection extends ClientConnection {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");

    private static final SocketAddress FAKE_ADDRESS =
            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);

    private final EmbeddedChannel embeddedChannel;
    private long discardedPackets;
    private boolean closed;

    public PrimeBotConnection() {
        super(NetworkSide.SERVERBOUND);

        try {
            EmbeddedChannel channel = new EmbeddedChannel();
            channel.pipeline().addLast("primebot_sink", this);
            channelActive(channel.pipeline().context(this));
            this.embeddedChannel = channel;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "[PrimeBot] Failed to initialize bot connection channel", e);
        }
    }

    // ── Outbound packet sink ────────────────────────────────────────────

    @Override
    public void send(Packet<?> packet) {
        discardedPackets++;
    }

    public void send(Packet<?> packet, net.minecraft.network.PacketCallbacks callbacks) {
        discardedPackets++;
    }

    // ── State transitions (no-ops) ──────────────────────────────────────

    @Override
    public <T extends PacketListener> void transitionInbound(
            NetworkState<T> state, T listener) {
        // CRITICAL: super.transitionInbound MUST run — it records the packet
        // listener (the ServerPlayNetworkHandler) on the connection, which is
        // what ClientConnection.tick() then ticks each server tick. A no-op
        // packetListener here freezes all bot movement.
        super.transitionInbound(state, listener);
    }

    @Override
    public void transitionOutbound(NetworkState<?> state) {
        // Super config would reconfigure our EmbeddedChannel's outbound pipeline;
        // safe to run — needed so the packet listener can send too.
        super.transitionOutbound(state);
    }

    @Override
    public void setInitialPacketListener(PacketListener listener) {
        // No-op
    }

    // ── Connection state ────────────────────────────────────────────────

    @Override
    public boolean isOpen() {
        return !closed && embeddedChannel.isOpen();
    }

    @Override
    public boolean isLocal() {
        return true;
    }

    @Override
    public SocketAddress getAddress() {
        return FAKE_ADDRESS;
    }

    // ── Disconnect / close ──────────────────────────────────────────────

    @Override
    public void disconnect(Text reason) {
        // No-op: PrimeBotManager owns lifecycle
    }

    @Override
    public void disconnect(DisconnectionInfo info) {
        // No-op
    }

    @Override
    public void handleDisconnection() {
        // No-op
    }

    /**
     * Intentionally NOT overridden — the vanilla {@link ClientConnection#tick()}
     * is required because it invokes {@code TickablePacketListener#tick()} on the
     * packet listener (the {@code ServerPlayNetworkHandler}), which is what runs
     * {@code ServerPlayerEntity.playerTick()} → movement physics. A no-op here
     * previously froze every PrimeBot (zero velocity, never ticked).
     */

    /**
     * Releases all resources. Drains buffered outbound messages to prevent
     * Netty reference-count leaks, then closes the embedded channel.
     * Safe to call multiple times.
     */
    public void close() {
        if (closed) return;
        closed = true;
        try {
            drainChannel();
            embeddedChannel.close();
        } catch (Exception e) {
            LOGGER.warn("[PrimeBot] Error closing bot connection", e);
        }
    }

    /** Total outbound packets discarded since creation. */
    public long getDiscardedPacketCount() {
        return discardedPackets;
    }

    private void drainChannel() {
        Object msg;
        while ((msg = embeddedChannel.readOutbound()) != null) {
            ReferenceCountUtil.release(msg);
            discardedPackets++;
        }
    }
}
