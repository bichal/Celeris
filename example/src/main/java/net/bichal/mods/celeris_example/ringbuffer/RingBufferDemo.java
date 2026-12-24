package net.bichal.mods.celeris_example.ringbuffer;

import net.bichal.mods.celeris.core.concurrency.MpscRingBuffer;
import net.bichal.mods.celeris.framework.async.AsyncResultQueue;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * {@link MpscRingBuffer} used directly: raw {@code long} values, no wrapper
 * object, no {@link AsyncResultQueue} in between. {@link #fireBurst} publishes
 * from {@value #PRODUCER_COUNT} threads at once (the multi-producer case this
 * class is built for), and {@link #drainTick}, called from the server thread
 * only, is the single consumer the "MPSC" contract requires. Draining from more
 * than one thread is undefined behavior: that is the trade it makes for its speed.
 *
 * <p>One of these lives as long as a server does. The game can start another
 * one later in the same JVM (a second singleplayer world), so nothing here is
 * created once and for all.
 */
public final class RingBufferDemo implements AutoCloseable {

    private static final int RING_CAPACITY = 1 << 8;
    static final int PRODUCER_COUNT = 8;
    private static final int MAX_DRAIN_PER_TICK = 64;

    /** That of the server that is running, from the first burst on. Server thread only. */
    private static RingBufferDemo current;

    private final MpscRingBuffer ring = new MpscRingBuffer(RING_CAPACITY, Long.BYTES);
    private final ExecutorService producers = Executors.newFixedThreadPool(PRODUCER_COUNT);
    private final long[] drainScratch = new long[MAX_DRAIN_PER_TICK];
    private long total;

    static RingBufferDemo current() {
        if (current == null) {
            current = new RingBufferDemo();
        }
        return current;
    }

    static void tickIfPresent() {
        if (current != null) {
            current.drainTick();
        }
    }

    static void unload() {
        if (current != null) {
            current.close();
            current = null;
        }
    }

    /** Submits {@value #PRODUCER_COUNT} publishes to the thread pool, which race with each other and with {@link #drainTick}. */
    public void fireBurst() {
        for (int i = 1; i <= PRODUCER_COUNT; i++) {
            long value = i;
            // Full means that the consumer is falling behind: the value is dropped. A mod that cannot
            // lose any keeps the ones refused and offers them again.
            producers.execute(() -> ring.tryPublish(value));
        }
    }

    /** Takes what arrived, at most {@value #MAX_DRAIN_PER_TICK} values. Once per tick, from the server thread. */
    public void drainTick() {
        int drained = ring.tryConsumeBatch(drainScratch, 0, MAX_DRAIN_PER_TICK);
        for (int i = 0; i < drained; i++) {
            total += drainScratch[i];
        }
    }

    /** The sum of everything drained so far. */
    public long total() {
        return total;
    }

    /** The producers have to be done before the memory they write to is freed. */
    @Override
    public void close() {
        producers.shutdown();
        boolean done = false;
        try {
            done = producers.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (done) {
            ring.close();
        }
    }
}
