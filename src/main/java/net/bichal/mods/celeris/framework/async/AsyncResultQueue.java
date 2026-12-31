package net.bichal.mods.celeris.framework.async;

import net.bichal.mods.celeris.core.concurrency.MpscRingBuffer;

import java.util.function.Consumer;

/**
 * Hands async work results from any number of worker threads back to a
 * single tick thread, without the tick thread ever blocking and without
 * allocating a queue node per result.
 *
 * <h2>Why this exists</h2>
 * A very common Minecraft-mod pattern: heavy work (I/O, pathfinding,
 * external computation, whatever) runs on a worker thread pool because it
 * cannot happen on the tick thread without stalling the game, but the
 * <i>result</i> of that work can only be applied to the world from the tick
 * thread. Most mods reach for {@code ConcurrentLinkedQueue<T>} plus a
 * drain-at-start-of-tick loop. That works, but it costs one heap allocation
 * per queued item (the linked-queue node) plus a CAS per {@code offer}/
 * {@code poll}. {@link AsyncResultQueue} is a drop-in replacement for that
 * exact pattern. The ring publishes slot numbers and protects the
 * corresponding references in a plain array.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Any number of worker threads may call {@link #offer} concurrently.</li>
 *   <li>{@link #drainTo} must only ever be called from a single thread --
 *       normally the tick thread, once per tick, at the start of tick
 *       processing. Same single-consumer contract as {@link MpscRingBuffer}
 *       itself.</li>
 *   <li>{@link #offer} never blocks. If the ring is full (the tick thread
 *       is falling behind), it returns {@code false} immediately and the
 *       caller decides what to do (drop, log, retry with backoff -- this
 *       class has no opinion, same as the underlying ring).</li>
 *   <li>{@code capacityPow2} must be a power of two, same requirement as
 *       {@link MpscRingBuffer}.</li>
 *   <li>{@code null} results are rejected -- {@code null} is used
 *       internally to mark a drained slot.</li>
 * </ul>
 *
 * <h2>Example</h2>
 * <pre>{@code
 * // module init, once:
 * AsyncResultQueue<PathResult> pathResults = new AsyncResultQueue<>(1 << 10);
 *
 * // worker thread, whenever a background pathfind finishes:
 * pathResults.offer(result); // true if accepted, false if the queue is full
 *
 * // server tick, once per tick, on the tick thread:
 * pathResults.drainTo(result -> applyPathToEntity(result), 64);
 * }</pre>
 */
public final class AsyncResultQueue<T> implements AutoCloseable {

    private final MpscRingBuffer ring;
    private Object[] slots;
    private final int capacity;

    public AsyncResultQueue(int capacityPow2) {
        this.ring = new MpscRingBuffer(capacityPow2, Long.BYTES);
        this.slots = new Object[capacityPow2];
        this.capacity = capacityPow2;
    }

    /**
     * Offers a result from any worker thread. Never blocks.
     * @return {@code true} if accepted, {@code false} if the queue is
     *         currently full (the consumer is falling behind) -- the caller
     *         decides whether to drop, log, or retry.
     */
    public boolean offer(T result) {
        if (result == null) {
            throw new NullPointerException("Celeris AsyncResultQueue does not accept null results");
        }

        long ticket = ring.reserveSlot();
        if (ticket < 0) {
            return false;
        }
        int index = (int) ring.slotIndexFor(ticket);

        // A plain write is enough: the release store that publishes the slot
        // below orders it, and the consumer reads it after its acquire load.
        slots[index] = result;
        ring.publishReservedNoPayload(ticket);
        return true;
    }

    /**
     * Drains up to {@code maxItems} results, calling {@code consumer} for
     * each one in publish order. Must only be called from a single thread.
     * Never blocks -- returns immediately once the ring has no more
     * published-but-undrained results, even if that's zero.
     *
     * @return number of results actually drained
     */
    public int drainTo(Consumer<T> consumer, int maxItems) {
        int clamped = Math.min(maxItems, capacity);
        int drained = 0;

        while (drained < clamped) {
            long slotIndex = ring.peekIndexedNoPayload();
            if (slotIndex < 0) break;
            int idx = (int) slotIndex;
            // The acquire in peek pairs with the release after storing this reference.
            @SuppressWarnings("unchecked")
            T result = (T) slots[idx];
            // Cleared before the slot is released (a release store), so the
            // producer that reuses it -- after an acquire -- writes after this.
            slots[idx] = null;
            ring.releaseConsumedNoPayload();
            consumer.accept(result);
            drained++;
        }
        return drained;
    }

    public int capacity() {
        return capacity;
    }

    @Override
    public void close() {
        ring.close();
        slots = null;
    }
}
