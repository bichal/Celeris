import net.bichal.mods.celeris.core.concurrency.MpscRingBuffer;
import net.bichal.mods.celeris.core.memory.backend.HeapMemoryBackend;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Correctness coverage for {@link MpscRingBuffer#tryConsumeBatch}, mirroring
 * {@code RingBufferSmokeTest}'s coverage of {@code tryConsume}. This exists
 * because the batch-drain path exercises different bookkeeping (single
 * readCursor release per batch instead of per item, early-stop on the first
 * unpublished slot within the batch) and had no correctness test of its own
 * -- only a throughput benchmark, which does not assert on ordering,
 * duplication, or loss.
 */
@SuppressWarnings("unused")
class RingBufferBatchSmokeTest {

    @Test
    void tryConsumeBatchHandlesConcurrentProducersWithoutLossOrDuplication() throws Exception {
        int producers = 8;
        int itemsPerProducer = 150_000;
        int maxBatch = 16; // smaller than capacity: forces partial batches too
        // Small capacity on purpose: forces frequent wraparound.
        try (MpscRingBuffer ring = new MpscRingBuffer(1 << 6, Long.BYTES)) {
            long[] out = new long[maxBatch];
            MpscStress.Result result = MpscStress.run(producers, itemsPerProducer, 5_000,
                    (p, i) -> ring.tryPublish(MpscStress.encode(p, i)),
                    sink -> {
                        int drained = ring.tryConsumeBatch(out, 0, maxBatch);
                        for (int i = 0; i < drained; i++) {
                            sink.acceptEncoded(out[i]);
                        }
                        return drained;
                    });
            result.assertExact(producers, itemsPerProducer, " via tryConsumeBatch");
            result.print("MpscRingBuffer (batch=" + maxBatch + ", " + producers + " producers)");
        }
    }

    @Test
    void tryConsumeBatchReturnsZeroWhenEmpty() {
        try (MpscRingBuffer ring = new MpscRingBuffer(1 << 4, Long.BYTES)) {
            long[] out = new long[8];
            int drained = ring.tryConsumeBatch(out, 0, 8);
            assertEquals(0, drained, "Draining an empty ring must return 0, not block or throw");
        }
    }

    @Test
    void tryConsumeBatchStopsAtFirstGapAndReturnsPartialBatch() {
        try (MpscRingBuffer ring = new MpscRingBuffer(1 << 4, Long.BYTES)) {
            // Publish exactly 3 items; nothing after them is available yet.
            for (long v = 1; v <= 3; v++) {
                assertTrue(ring.tryPublish(v), "publish should succeed on empty ring");
            }

            long[] out = new long[10];
            int drained = ring.tryConsumeBatch(out, 0, 10);

            assertEquals(3, drained, "Batch must stop at the first unpublished slot, not block waiting for more");
            for (int i = 0; i < 3; i++) {
                assertEquals(i + 1L, out[i], "Item at batch position " + i + " does not match publish order");
            }
        }
    }

    /** An exception half way through a batch must not leave a slot that is neither published nor consumed. */
    @Test
    void aBatchThatThrowsHalfWayDoesNotStopTheRing() {
        try (HeapMemoryBackend backend = new HeapMemoryBackend();
             MpscRingBuffer ring = new MpscRingBuffer(backend, 1 << 4, Long.BYTES)) {
            for (long v = 1; v <= 6; v++) {
                assertTrue(ring.tryPublish(v));
            }
            long[] small = new long[2];
            assertThrows(IndexOutOfBoundsException.class, () -> ring.tryConsumeBatch(small, 0, 10));
            assertArrayEquals(new long[] {1, 2}, small);
            assertEquals(3L, ring.tryConsume(-1L), "the rest is still there, in order");

            long out = backend.allocate(64, 8);
            assertThrows(IllegalStateException.class, () -> ring.tryConsumeBatchIndexed(backend, out, 0, 8, 10, slot -> {
                throw new IllegalStateException("sink");
            }));
            assertEquals(4L, backend.getLong(out, 0));
            assertEquals(5L, ring.tryConsume(-1L), "the item the sink refused is consumed");
            assertEquals(6L, ring.tryConsume(-1L));
            assertFalse(ring.hasNext());
            for (long v = 0; v < 40; v++) {
                assertTrue(ring.tryPublish(v));
                assertEquals(v, ring.tryConsume(-1L));
            }
        }
    }
}
