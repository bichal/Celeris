import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** What the three backends promise alike: handles, alignment, limits and what a closed one does. */
class MemoryBackendTest {

    @TestFactory
    Stream<DynamicTest> everyBackend() {
        return Stream.of(
                onEach("aHandleNeverReachesTheNextAllocationInItsSlot", this::aHandleNeverReachesTheNextAllocationInItsSlot),
                onEach("memoryThatWasFreedComesBackEmptyAndNoLarger", this::memoryThatWasFreedComesBackEmptyAndNoLarger),
                onEach("theTableGrows", this::theTableGrows),
                onEach("everyPowerOfTwoIsAnAlignment", this::everyPowerOfTwoIsAnAlignment),
                onEach("sizesThatOverflowAreRefused", this::sizesThatOverflowAreRefused),
                onEach("accessesOutsideAnAllocationAreRefused", this::accessesOutsideAnAllocationAreRefused),
                onEach("aFillThatDoesNotFitWritesNothing", this::aFillThatDoesNotFitWritesNothing),
                onEach("aClosedBackendRefusesEverything", this::aClosedBackendRefusesEverything),
                onEach("threadsAllocateAndFreeAtOnce", this::threadsAllocateAndFreeAtOnce)
        ).flatMap(tests -> tests);
    }

    private static Stream<DynamicTest> onEach(String name, Check check) {
        return MemoryBackends.all().stream()
                .map(backend -> DynamicTest.dynamicTest(name + ": " + backend.name(), () -> check.run(backend)));
    }

    private interface Check {
        void run(MemoryBackend backend) throws Exception;
    }

    private void aHandleNeverReachesTheNextAllocationInItsSlot(MemoryBackend backend) {
        try (backend) {
            Set<Long> seen = new HashSet<>();
            for (int i = 0; i < 100; i++) {
                long handle = backend.allocate(16, 8);
                assertTrue(handle > 0, "a handle is positive");
                assertTrue(seen.add(handle), "a handle names one allocation");
                assertEquals(0L, backend.getLong(handle, 0), "allocations start zeroed");
                backend.setLong(handle, 0, -1L);
                backend.free(handle);
                backend.free(handle);
                assertThrows(IllegalStateException.class, () -> backend.getLong(handle, 0));
            }
            long live = backend.allocate(16, 8);
            seen.forEach(backend::free);
            backend.free(0L);
            backend.setLong(live, 8, 7L);
            assertEquals(7L, backend.getLong(live, 8), "freeing stale handles leaves the live one alone");
        }
    }

    private void memoryThatWasFreedComesBackEmptyAndNoLarger(MemoryBackend backend) {
        try (backend) {
            Random random = new Random(5);
            List<long[]> live = new ArrayList<>();
            for (int i = 0; i < 3000; i++) {
                if (live.size() > 20 || !live.isEmpty() && random.nextInt(3) == 0) {
                    long[] one = live.remove(random.nextInt(live.size()));
                    for (long at = 0; at < one[1]; at += 509) {
                        assertEquals((byte) one[0], backend.getByte(one[0], at), "nobody else writes here");
                    }
                    backend.free(one[0]);
                    continue;
                }
                int size = 1 + random.nextInt(random.nextInt(50) == 0 ? 3 << 20 : 20_000), alignment = 1 << random.nextInt(9);
                long handle = backend.allocate(size, alignment);
                if (backend.supportsRawAddress()) {
                    assertEquals(0L, backend.rawAddress(handle, 0, size) % alignment);
                }
                byte[] all = new byte[size];
                backend.copyToHeap(handle, 0, all, 0, size);
                assertArrayEquals(new byte[size], all);
                assertThrows(IndexOutOfBoundsException.class, () -> backend.getByte(handle, size));
                backend.fill(handle, 0, size, (byte) handle);
                live.add(new long[] {handle, size});
            }
        }
    }

    private void theTableGrows(MemoryBackend backend) {
        try (backend) {
            List<Long> handles = new ArrayList<>();
            for (int i = 0; i < 1000; i++) {
                long handle = backend.allocate(8, 8);
                backend.setLong(handle, 0, i);
                handles.add(handle);
            }
            for (int i = 0; i < handles.size(); i++) {
                assertEquals(i, backend.getLong(handles.get(i), 0));
            }
        }
    }

    private void everyPowerOfTwoIsAnAlignment(MemoryBackend backend) {
        try (backend) {
            for (int alignment = 1; alignment <= 1 << 16; alignment <<= 1) {
                long handle = backend.allocate(24, alignment);
                if (backend.supportsRawAddress()) {
                    assertEquals(0L, backend.rawAddress(handle, 0, 24) % alignment);
                } else {
                    assertEquals(0, backend.byteBuffer(handle, 0, 24).alignmentOffset(0, alignment));
                }
            }
            assertThrows(IllegalArgumentException.class, () -> backend.allocate(24, 0));
            assertThrows(IllegalArgumentException.class, () -> backend.allocate(24, 24));
        }
    }

    private void sizesThatOverflowAreRefused(MemoryBackend backend) {
        try (backend) {
            assertThrows(IllegalArgumentException.class, () -> backend.allocate(-1, 8));
            // With the alignment on top it would wrap to a tiny block.
            assertThrows(Throwable.class, () -> backend.allocate(Long.MAX_VALUE - 8, 64));
            assertThrows(Throwable.class, () -> backend.allocate(Integer.MAX_VALUE - 64L, 1L << 62));
            long handle = backend.allocate(8, 8);
            assertEquals(0L, backend.getLong(handle, 0), "it still works");
        }
    }

    private void accessesOutsideAnAllocationAreRefused(MemoryBackend backend) {
        try (backend) {
            long handle = backend.allocate(16, 8);
            assertThrows(IndexOutOfBoundsException.class, () -> backend.getLong(handle, 9));
            assertThrows(IndexOutOfBoundsException.class, () -> backend.setByte(handle, -1, (byte) 0));
            assertThrows(IndexOutOfBoundsException.class, () -> backend.copyFromHeap(handle, 8, new byte[16], 0, 9));
        }
    }

    private void aFillThatDoesNotFitWritesNothing(MemoryBackend backend) {
        try (backend) {
            long handle = backend.allocate(32, 8);
            assertThrows(IndexOutOfBoundsException.class, () -> backend.fill(handle, 0, 33, (byte) 7));
            assertThrows(IndexOutOfBoundsException.class, () -> backend.fill(handle, 16, -8, (byte) 7));
            for (int i = 0; i < 32; i++) {
                assertEquals(0, backend.getByte(handle, i));
            }
            backend.fill(handle, 3, 29, (byte) 7);
            for (int i = 0; i < 32; i++) {
                assertEquals(i < 3 ? 0 : 7, backend.getByte(handle, i));
            }
        }
    }

    private void aClosedBackendRefusesEverything(MemoryBackend backend) {
        long handle = backend.allocate(8, 8);
        backend.close();
        backend.close();
        backend.free(handle);
        assertThrows(IllegalStateException.class, () -> backend.getLong(handle, 0));
        assertThrows(IllegalStateException.class, () -> backend.allocate(8, 8));
    }

    private void threadsAllocateAndFreeAtOnce(MemoryBackend backend) throws InterruptedException {
        try (backend) {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread[] threads = new Thread[4];
            for (int t = 0; t < threads.length; t++) {
                long mark = t + 1;
                threads[t] = new Thread(() -> {
                    long[] mine = new long[40];
                    for (int round = 0; round < 60; round++) {
                        for (int i = 0; i < mine.length; i++) {
                            mine[i] = backend.allocate(8, 8);
                            backend.setLong(mine[i], 0, mark);
                        }
                        for (long handle : mine) {
                            assertEquals(mark, backend.getLong(handle, 0), "nobody else has this allocation");
                            backend.free(handle);
                        }
                    }
                });
                threads[t].setUncaughtExceptionHandler((thread, e) -> failure.set(e));
                threads[t].start();
            }
            for (Thread thread : threads) {
                thread.join();
            }
            assertNull(failure.get(), () -> String.valueOf(failure.get()));
        }
    }
}
