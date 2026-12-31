import net.bichal.mods.celeris.core.memory.StreamCompression;
import net.bichal.mods.celeris.core.memory.StreamCompression.Format;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Streams give back every piece as it was, with later ones smaller, whatever the buffers are; and refuse what is damaged. */
class StreamCompressionTest {

    private static void require(Format format) {
        RequireNative.assumeOrFail(StreamCompression.isAvailable(format), "no bundled libzstd for this platform");
    }

    /** One test for each format. */
    private static Stream<DynamicTest> each(Consumer<Format> test) {
        return Stream.of(Format.values()).map(format -> DynamicTest.dynamicTest(format.name(), () -> {
            require(format);
            test.accept(format);
        }));
    }

    private static ByteBuffer buffer(byte[] data, boolean direct) {
        return direct ? ByteBuffer.allocateDirect(data.length).put(data).flip() : ByteBuffer.wrap(data);
    }

    /** Through destinations of {@code room} bytes. */
    private static byte[] through(ByteBuffer src, int room, boolean direct, java.util.function.BiPredicate<ByteBuffer, ByteBuffer> step) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        boolean done;
        do {
            ByteBuffer dst = direct ? ByteBuffer.allocateDirect(room) : ByteBuffer.allocate(room);
            done = step.test(src, dst);
            assertTrue(done || !dst.hasRemaining(), "stopped with room left");
            byte[] part = new byte[dst.flip().remaining()];
            dst.get(part);
            all.writeBytes(part);
        } while (!done);
        assertFalse(src.hasRemaining());
        return all.toByteArray();
    }

    /** A flush that does not fit must not begin again for ever. */
    @TestFactory
    Stream<DynamicTest> anyRoomIsEnough() {
        return each(format -> {
            Random random = new Random(8);
            for (int room = 1; room <= 70; room++) {
                try (var there = StreamCompression.compressor(format, 3, 15); var here = StreamCompression.decompressor(format, 15)) {
                    for (int size : new int[]{1, 0, 300, 2, 1000}) {
                        byte[] piece = new byte[size];
                        random.nextBytes(piece);
                        byte[] small = through(buffer(piece, true), room, true, there::compress);
                        assertTrue(small.length < size + 60, small.length + " bytes for " + size + " with room for " + room);
                        assertArrayEquals(piece, through(buffer(small, true), 2000, true, here::decompress));
                    }
                }
            }
        });
    }

    @TestFactory
    Stream<DynamicTest> everyPieceComesBackAtOnce() {
        return each(this::everyPieceComesBackAtOnce);
    }

    private void everyPieceComesBackAtOnce(Format format) {
        Random random = new Random(7);
        try (var out = StreamCompression.compressor(format, 3, 17); var in = StreamCompression.decompressor(format, 17)) {
            byte[] last = {};
            for (int i = 0; i < 400; i++) {
                byte[] piece = new byte[i % 50 == 0 ? 0 : random.nextInt(i % 40 == 1 ? 300_000 : 2_000)];
                random.nextBytes(piece);
                if (i % 3 != 0) { // much as the last one
                    System.arraycopy(last, 0, piece, 0, Math.min(last.length, piece.length));
                }
                last = piece;
                boolean direct = i % 2 == 0;
                byte[] packed = through(buffer(piece, direct), 1 + random.nextInt(5_000), i % 5 != 0, out::compress);
                assertArrayEquals(piece, through(buffer(packed, i % 7 != 0), 1 + random.nextInt(5_000), direct, in::decompress), "piece " + i);
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> whatWasSeenBeforeTakesNextToNothing() {
        return each(this::whatWasSeenBeforeTakesNextToNothing);
    }

    private void whatWasSeenBeforeTakesNextToNothing(Format format) {
        byte[] piece = new byte[3_000];
        new Random(1).nextBytes(piece);
        try (var out = StreamCompression.compressor(format, 1, 15)) {
            assertTrue(through(buffer(piece, true), 8_000, true, out::compress).length > 2_900);
            assertTrue(through(buffer(piece, true), 8_000, true, out::compress).length < 100);
            assertTrue(out.memory() > 0);
        }
    }

    @TestFactory
    Stream<DynamicTest> damagedDataIsRefusedOrDiffers() {
        return each(this::damagedDataIsRefusedOrDiffers);
    }

    private void damagedDataIsRefusedOrDiffers(Format format) {
        Random random = new Random(3);
        for (int round = 0; round < 300; round++) {
            byte[] noise = new byte[random.nextInt(2_000)];
            random.nextBytes(noise);
            try (var in = StreamCompression.decompressor(format, 15)) {
                in.decompress(buffer(noise, true), ByteBuffer.allocateDirect(50_000));
            } catch (IllegalStateException refused) {
                assertTrue(refused.getMessage().contains("failed"));
            }
        }
    }

    @Test
    void aWindowLargerThanAllowedIsRefused() {
        require(Format.ZSTD);
        byte[] piece = new byte[10_000];
        Arrays.fill(piece, (byte) 5);
        try (var out = StreamCompression.compressor(Format.ZSTD, 3, 20); var in = StreamCompression.decompressor(Format.ZSTD, 15)) {
            long before = in.memory();
            byte[] packed = through(buffer(piece, true), 12_000, true, out::compress);
            assertThrows(IllegalStateException.class, () -> in.decompress(buffer(packed, true), ByteBuffer.allocateDirect(20_000)));
            assertEquals(before, in.memory(), "window memory reserved despite exceeding maxWindowLog");
        }
    }

    @Test
    void smallWindowCapsHashAndChainTables() {
        require(Format.ZSTD);
        byte[] piece = new byte[4_096];
        new Random(9).nextBytes(piece);
        try (var out = StreamCompression.compressor(Format.ZSTD, 6, 15)) {
            through(buffer(piece, true), 8_192, true, out::compress);
            assertTrue(out.memory() < 512L << 10, "expected < 512 KB for w=15, got " + out.memory());
        }
    }

    @TestFactory
    Stream<DynamicTest> closedOnesAndBadArgumentsThrow() {
        return each(this::closedOnesAndBadArgumentsThrow);
    }

    private void closedOnesAndBadArgumentsThrow(Format format) {
        var out = StreamCompression.compressor(format, 3, 15);
        out.close();
        out.close();
        assertThrows(IllegalStateException.class, () -> out.compress(ByteBuffer.allocateDirect(1), ByteBuffer.allocateDirect(9)));
        assertThrows(IllegalStateException.class, out::memory);
        var in = StreamCompression.decompressor(format, 15);
        in.close();
        in.close();
        assertThrows(IllegalStateException.class, () -> in.decompress(ByteBuffer.allocateDirect(1), ByteBuffer.allocateDirect(9)));
        assertThrows(IllegalStateException.class, in::memory);
        assertThrows(NullPointerException.class, () -> StreamCompression.isAvailable(null));
        assertThrows(NullPointerException.class, () -> StreamCompression.compressor(null, 3, 15));
        assertThrows(NullPointerException.class, () -> StreamCompression.decompressor(null, 15));
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.compressor(format, 0, 15));
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.compressor(format, 3, 40));
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.decompressor(format, 5));
    }

    @TestFactory
    Stream<DynamicTest> readOnlySlicedAliasedAndZeroLengthBuffers() {
        return each(this::readOnlySlicedAliasedAndZeroLengthBuffers);
    }

    private void readOnlySlicedAliasedAndZeroLengthBuffers(Format format) {
        try (var out = StreamCompression.compressor(format, 3, 16); var in = StreamCompression.decompressor(format, 16)) {
            for (boolean direct : new boolean[]{true, false}) {
                for (int dstCap : new int[]{64, 0}) {
                    ByteBuffer src = direct ? ByteBuffer.allocateDirect(16) : ByteBuffer.allocate(16);
                    ByteBuffer roDst = (direct ? ByteBuffer.allocateDirect(dstCap) : ByteBuffer.allocate(dstCap)).asReadOnlyBuffer();
                    assertThrows(ReadOnlyBufferException.class, () -> out.compress(src, roDst));
                    assertEquals(0, src.position());
                    assertThrows(ReadOnlyBufferException.class, () -> in.decompress(src, roDst));
                    assertEquals(0, src.position());
                }
            }

            ByteBuffer same = ByteBuffer.allocateDirect(64);
            assertThrows(IllegalArgumentException.class, () -> out.compress(same, same));
            assertThrows(IllegalArgumentException.class, () -> in.decompress(same, same));

            // Sliced direct and heap buffers, including a heap buffer larger than the 256 KB bounce cap.
            byte[] big = new byte[300_000];
            new Random(11).nextBytes(big);
            ByteBuffer heapParent = ByteBuffer.allocate(big.length + 31);
            heapParent.position(17).limit(17 + big.length);
            ByteBuffer heapSlice = heapParent.slice().put(big).flip().asReadOnlyBuffer();
            byte[] packed = through(heapSlice, 65_536, false, out::compress);
            assertArrayEquals(big, through(ByteBuffer.wrap(packed).asReadOnlyBuffer(), 65_536, false, in::decompress));

            // Zero-length buffers and >16 consecutive empty calls must not trip noForwardProgress.
            assertFalse(out.compress(ByteBuffer.allocateDirect(8), ByteBuffer.allocateDirect(0)));
            for (int i = 0; i < 20; i++) {
                assertTrue(in.decompress(ByteBuffer.allocateDirect(0), ByteBuffer.allocateDirect(64)));
                assertFalse(in.decompress(ByteBuffer.allocateDirect(8), ByteBuffer.allocateDirect(0)));
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> failurePreservesPositionsAndBlocksReuse() {
        return each(this::failurePreservesPositionsAndBlocksReuse);
    }

    private void failurePreservesPositionsAndBlocksReuse(Format format) {
        byte[] valid;
        try (var out = StreamCompression.compressor(format, 3, 16)) {
            byte[] msg = new byte[512];
            Arrays.fill(msg, (byte) 'A');
            valid = through(buffer(msg, true), 1_024, true, out::compress);
        }
        byte[] broken = Arrays.copyOf(valid, valid.length + 64);
        for (int i = valid.length; i < broken.length; i++) {
            broken[i] = (byte) (0xFF ^ (i * 13));
        }
        for (boolean direct : new boolean[]{true, false}) {
            try (var in = StreamCompression.decompressor(format, 16)) {
                ByteBuffer src = buffer(broken, direct);
                ByteBuffer dst = direct ? ByteBuffer.allocateDirect(4_096) : ByteBuffer.allocate(4_096);
                dst.position(10);
                assertThrows(IllegalStateException.class, () -> in.decompress(src, dst));
                assertEquals(0, src.position());
                assertEquals(10, dst.position());
                assertThrows(IllegalStateException.class, () -> in.decompress(ByteBuffer.allocateDirect(4), ByteBuffer.allocateDirect(64)));
            }
        }
    }

    @TestFactory
    Stream<DynamicTest> concurrentUseAndCloseAreSafe() {
        return each(this::concurrentUseAndCloseAreSafe);
    }

    private void concurrentUseAndCloseAreSafe(Format format) {
        try {
            for (int i = 0; i < 80; i++) {
                var out = StreamCompression.compressor(format, 3, 16);
                ByteBuffer src = ByteBuffer.allocateDirect(32_768);
                ByteBuffer dst = ByteBuffer.allocateDirect(65_536);
                CountDownLatch started = new CountDownLatch(1);
                AtomicReference<Throwable> unexpected = new AtomicReference<>();
                Thread worker = new Thread(() -> {
                    started.countDown();
                    for (int k = 0; k < 20; k++) {
                        src.clear();
                        dst.clear();
                        try {
                            out.compress(src, dst);
                        } catch (IllegalStateException closed) {
                            break;
                        } catch (Throwable t) {
                            unexpected.set(t);
                            break;
                        }
                    }
                });
                worker.start();
                started.await();
                out.close();
                out.close();
                worker.join();
                assertNull(unexpected.get(), () -> "unexpected failure: " + unexpected.get());
            }

            try (var out = StreamCompression.compressor(format, 3, 16)) {
                AtomicReference<Throwable> unexpected = new AtomicReference<>();
                Runnable job = () -> {
                    ByteBuffer src = ByteBuffer.allocateDirect(16_384);
                    ByteBuffer dst = ByteBuffer.allocateDirect(32_768);
                    for (int k = 0; k < 60 && unexpected.get() == null; k++) {
                        src.clear();
                        dst.clear();
                        try {
                            out.compress(src, dst);
                        } catch (Throwable t) {
                            unexpected.set(t);
                        }
                    }
                };
                Thread t1 = new Thread(job), t2 = new Thread(job);
                t1.start();
                t2.start();
                t1.join();
                t2.join();
                assertNull(unexpected.get(), () -> "concurrent compress failed: " + unexpected.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(e);
        }
    }

    @TestFactory
    Stream<DynamicTest> heapPacketsWithChangingLimits() {
        return each(format -> {
            Random random = new Random(17);
            ByteBuffer input = ByteBuffer.allocate(1024), packed = ByteBuffer.allocate(1024), back = ByteBuffer.allocate(1024);
            try (var out = StreamCompression.compressor(format, 3, 17);
                 var in = StreamCompression.decompressor(format, 17)) {
                for (int i = 0; i < 400; i++) {
                    random.nextBytes(input.array());
                    int size = 20 + random.nextInt(181);
                    input.clear().position(9).limit(9 + size);
                    packed.clear().position(7).limit(7 + size + 64);
                    assertTrue(out.compress(input.asReadOnlyBuffer(), packed));
                    back.clear().position(3).limit(4 + size);
                    assertTrue(in.decompress(packed.flip().position(7), back));
                    assertEquals(input, back.flip().position(3));
                    assertFalse(packed.hasRemaining());
                }
            }
        });
    }
}
