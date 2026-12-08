package com.frameflags.unstablepvppractice.primebot.bot;

import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;

/**
 * Holds an inbound velocity packet for a configured number of ticks before the
 * bot applies it. A real client receives the packet at ping latency; applying
 * it on the next tick makes a server-side bot react noticeably early.
 *
 * <p>{@code 0} is deliberately a no-op so existing profiles keep their measured
 * behaviour. Entries are FIFO by due tick; when several come due together the
 * newest wins, matching a client that would have applied the latest packet.
 */
public final class BotKnockbackQueue {

    private record Pending(long dueTick, Vec3d velocity) {}

    private final ArrayDeque<Pending> pending = new ArrayDeque<>();

    /** Queues a packet; a non-positive delay means the caller applies it now. */
    public void enqueue(long now, int delayTicks, Vec3d velocity) {
        if (velocity == null || delayTicks <= 0) return;
        pending.addLast(new Pending(now + delayTicks, velocity));
    }

    /** Returns the newest velocity due at {@code now}, or {@code null}. */
    public Vec3d drain(long now) {
        Vec3d due = null;
        while (!pending.isEmpty() && pending.peekFirst().dueTick() <= now) {
            due = pending.removeFirst().velocity();
        }
        return due;
    }

    /** Drops all buffered packets, e.g. when the entity is replaced on respawn. */
    public void clear() {
        pending.clear();
    }

    public int size() {
        return pending.size();
    }
}
