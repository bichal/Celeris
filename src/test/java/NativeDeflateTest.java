import net.bichal.mods.celeris.core.memory.HeapDeflate;
import net.bichal.mods.celeris.core.memory.NativeDeflate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Native libdeflate against the JDK's zlib: each reads what the other writes, and both refuse the same input. */
class NativeDeflateTest {

    private static final int[] SIZES = {1, 2, 100, 1023, 1024, 4096, 65_537, 300_000};

    @BeforeAll
    static void needsTheLibrary() {
        RequireNative.assumeOrFail(NativeDeflate.available(), "no native library for this platform");
    }

    @Test
    void levelsItDoesNotHaveAreRefused() {
        byte[] data = new byte[2048];
        for (int level : new int[]{-1, NativeDeflate.MIN_LEVEL - 1, NativeDeflate.MAX_LEVEL + 1}) {
            assertThrows(IllegalArgumentException.class, () -> NativeDeflate.compress(data, 0, 1024, data, 1024, 1024, level));
        }
    }

    @Test
    void theJdkReadsEveryLevel() throws DataFormatException {
        for (int size : SIZES) {
            byte[] data = data(size, size);
            for (int level = NativeDeflate.MIN_LEVEL; level <= NativeDeflate.MAX_LEVEL; level++) {
                byte[] packed = new byte[NativeDeflate.bound(size) + 7];
                int written = NativeDeflate.compress(data, 0, size, packed, 7, packed.length - 7, level);
                assertTrue(written > 0, "size " + size + " level " + level);
                Inflater inflater = new Inflater();
                inflater.setInput(packed, 7, written);
                byte[] back = new byte[size];
                assertEquals(size, inflater.inflate(back));
                assertTrue(inflater.finished() || inflater.inflate(new byte[1]) == 0 && inflater.finished());
                inflater.end();
                assertArrayEquals(data, back);
            }
        }
    }

    @Test
    void readsWhatTheJdkWrites() {
        for (int size : SIZES) {
            byte[] data = data(size, size + 1);
            for (int level = 0; level <= 9; level++) {
                byte[] packed = jdkDeflate(data, level);
                byte[] back = new byte[size + 10];
                assertEquals(size, NativeDeflate.decompress(packed, 0, packed.length, back, 5, size));
                assertArrayEquals(data, Arrays.copyOfRange(back, 5, 5 + size));
                assertEquals(0, back[4] | back[5 + size], "outside its range");
            }
        }
    }

    @Test
    void incompressibleInputNeverExceedsTheBound() {
        for (int size : SIZES) {
            byte[] noise = new byte[size];
            new Random(size).nextBytes(noise);
            for (int level = NativeDeflate.MIN_LEVEL; level <= NativeDeflate.MAX_LEVEL; level++) {
                byte[] packed = new byte[NativeDeflate.bound(size)];
                assertTrue(NativeDeflate.compress(noise, 0, size, packed, 0, packed.length, level) > 0);
            }
            assertNull(HeapDeflate.deflateIfSmaller(noise, 6), "noise does not get smaller");
        }
    }

    @Test
    void refusesDamagedInputAsBefore() {
        byte[] data = data(20_000, 5);
        byte[] packed = HeapDeflate.deflateIfSmaller(data, 1);
        assertNotNull(packed);
        byte[] out = new byte[data.length];
        HeapDeflate.inflateExactly(packed, out);
        assertArrayEquals(data, out);

        assertEquals(NativeDeflate.NO_SPACE, NativeDeflate.decompress(packed, 0, packed.length, out, 0, out.length - 1));
        assertMessage("more than the 19999 bytes", packed, new byte[data.length - 1]);
        assertMessage("truncated", packed, new byte[data.length + 1]);
        assertMessage("truncated", Arrays.copyOf(packed, packed.length / 2), new byte[data.length]);
        Random random = new Random(9);
        for (int i = 0; i < 3000; i++) {
            byte[] damaged = packed.clone();
            damaged[random.nextInt(damaged.length)] ^= (byte) (1 << random.nextInt(8));
            byte[] back = new byte[data.length];
            try {
                HeapDeflate.inflateExactly(damaged, back);
            } catch (IllegalStateException refused) {
                continue;
            }
            assertArrayEquals(data, back, "taken as good: only the unused bits at the end of the stream may change");
        }
    }

    @Test
    void rangesOutsideAnArrayAreRefused() {
        byte[] small = new byte[10];
        assertThrows(IndexOutOfBoundsException.class, () -> NativeDeflate.compress(small, 5, 6, new byte[100], 0, 100, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> NativeDeflate.compress(small, 0, 10, new byte[100], 1, 100, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> NativeDeflate.decompress(small, -1, 5, new byte[100], 0, 100));
        assertThrows(IndexOutOfBoundsException.class, () -> NativeDeflate.decompress(small, 0, 10, new byte[5], 0, 6));
        assertThrows(IllegalArgumentException.class, () -> NativeDeflate.compress(1L, -1, 1L, 10, 1));
        assertThrows(IllegalArgumentException.class, () -> NativeDeflate.decompress(1L, 10, 1L, -1));
    }

    @Test
    void manyThreadsShareIt() throws InterruptedException {
        Thread[] threads = new Thread[8];
        Throwable[] failure = new Throwable[1];
        for (int t = 0; t < threads.length; t++) {
            int seed = t;
            threads[t] = new Thread(() -> {
                for (int i = 0; i < 300; i++) {
                    byte[] data = data(1024 + (seed * 31 + i * 17) % 9000, seed * 1000 + i);
                    byte[] packed = HeapDeflate.deflateIfSmaller(data, 1 + (i + seed) % 9);
                    byte[] back = new byte[data.length];
                    HeapDeflate.inflateExactly(packed, back);
                    assertArrayEquals(data, back);
                }
            });
            threads[t].setUncaughtExceptionHandler((thread, e) -> failure[0] = e);
            threads[t].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertNull(failure[0], () -> String.valueOf(failure[0]));
    }

    private static void assertMessage(String part, byte[] packed, byte[] dst) {
        String message = assertThrows(IllegalStateException.class, () -> HeapDeflate.inflateExactly(packed, dst)).getMessage();
        assertTrue(message.contains(part), message);
    }

    private static byte[] jdkDeflate(byte[] data, int level) {
        Deflater deflater = new Deflater(level);
        deflater.setInput(data);
        deflater.finish();
        byte[] out = new byte[data.length * 2 + 100];
        int size = deflater.deflate(out);
        assertTrue(deflater.finished());
        deflater.end();
        return Arrays.copyOf(out, size);
    }

    /** Runs, repeats and some noise, like block data. */
    private static byte[] data(int size, int seed) {
        Random random = new Random(seed);
        byte[] data = new byte[size];
        for (int i = 0; i < size; ) {
            int run = Math.min(size - i, 1 + random.nextInt(60));
            byte value = (byte) random.nextInt(12);
            for (int k = 0; k < run; k++) {
                data[i++] = random.nextInt(9) == 0 ? (byte) random.nextInt(40) : value;
            }
        }
        return data;
    }
}
