import net.bichal.mods.celeris.core.memory.StreamCompression;
import net.bichal.mods.celeris.core.memory.StreamCompression.Format;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;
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
            byte[] packed = through(buffer(piece, true), 12_000, true, out::compress);
            assertThrows(IllegalStateException.class, () -> in.decompress(buffer(packed, true), ByteBuffer.allocateDirect(20_000)));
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
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.compressor(format, 0, 15));
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.compressor(format, 3, 40));
        assertThrows(IllegalArgumentException.class, () -> StreamCompression.decompressor(format, 5));
    }
}
