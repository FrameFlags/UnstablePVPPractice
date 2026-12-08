package com.frameflags.unstablepvppractice.primebot.actuation;

import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Queue;
import java.util.function.Consumer;

/**
 * Bounded, FIFO action buffer for one-shot {@link BotAction} events.
 *
 * <p>Actions enqueued here are drained and executed exactly once during the server
 * tick's actuation pass, then immediately removed.
 */
public final class ActionQueue implements Iterable<BotAction> {

    private static final Logger LOGGER = LoggerFactory.getLogger("primebot");
    public static final int DEFAULT_MAX_CAPACITY = 16;

    private final int maxCapacity;
    private final Queue<BotAction> queue;

    public ActionQueue() {
        this(DEFAULT_MAX_CAPACITY);
    }

    public ActionQueue(int maxCapacity) {
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be positive, got " + maxCapacity);
        }
        this.maxCapacity = maxCapacity;
        this.queue = new ArrayDeque<>(maxCapacity);
    }

    /**
     * Enqueues a one-shot action to be executed during the next actuation pass.
     *
     * @param action action to enqueue
     * @return {@code true} if enqueued, {@code false} if the queue is at capacity
     */
    public boolean enqueue(BotAction action) {
        Objects.requireNonNull(action, "action");
        if (queue.size() >= maxCapacity) {
            LOGGER.warn("[PrimeBot] ActionQueue overflow (max={}); dropping action {}",
                    maxCapacity, action.getClass().getSimpleName());
            return false;
        }
        return queue.offer(action);
    }

    /**
     * Drains all queued actions in FIFO order and executes each on the player entity.
     *
     * @param player player entity to execute actions on
     * @return the number of actions executed
     */
    public int drainAndExecute(ServerPlayerEntity player) {
        return drainAndExecute(player, null);
    }

    /**
     * Drains and executes the queue, reporting each action that actually ran.
     *
     * <p>The observer fires after {@code execute} returns normally, so a
     * recorder never labels a sample with an action that threw. Passing
     * {@code null} is the default path and adds no work.
     *
     * @param player   player entity to execute actions on
     * @param observer called once per successfully executed action, may be null
     * @return the number of actions executed
     */
    public int drainAndExecute(ServerPlayerEntity player, Consumer<BotAction> observer) {
        if (queue.isEmpty()) return 0;

        int executed = 0;
        while (!queue.isEmpty()) {
            BotAction action = queue.poll();
            try {
                action.execute(player);
                executed++;
                if (observer != null) {
                    observer.accept(action);
                }
            } catch (Exception e) {
                LOGGER.error("[PrimeBot] Error executing action {}", action.getClass().getSimpleName(), e);
            }
        }
        return executed;
    }

    /**
     * True when a queued action will cancel the current item use. The
     * actuation pass uses this to drop guards before any queued swing drains;
     * see {@code PrimeBotManager.tickActuationAll}.
     */
    public boolean hasClearActiveItem() {
        for (BotAction action : queue) {
            if (action instanceof BotAction.ClearActiveItem) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when a queued action will change the held item before the queue
     * drains. A swing queued behind the swap would land with the new item
     * while its charge was measured on the old one; see
     * {@code PrimeBotActuator.attack}.
     */
    public boolean hasPendingSlotSelection() {
        for (BotAction action : queue) {
            if (action instanceof BotAction.SelectHotbarSlot
                    || action instanceof BotAction.SwapInventoryWithHotbarSlot) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when a queued action will move an item into the offhand before the
     * queue drains. The totem pass uses it to avoid queueing a second swap
     * against a snapshot that has not seen the first one yet.
     */
    public boolean hasPendingOffhandSwap() {
        for (BotAction action : queue) {
            if (action instanceof BotAction.SwapOffhandWithSlot) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return queue.size();
    }

    /** Ordered snapshot of the queued actions, for tests and diagnostics. */
    @Override
    public java.util.Iterator<BotAction> iterator() {
        return java.util.List.copyOf(queue).iterator();
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public void clear() {
        queue.clear();
    }

    public int getMaxCapacity() {
        return maxCapacity;
    }
}
