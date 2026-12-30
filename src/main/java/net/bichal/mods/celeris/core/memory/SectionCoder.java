package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.util.LoadFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.util.Objects;

/**
 * Codes the sections of chunks, 16 by 16 by 16 blocks and their light, by what each block is next to: a third of what general
 * compression makes of them. It remembers what it has coded, so both ends have to code the same sections in the same order.
 *
 * <p>This is the native half of Fast Packets's chunk coding, which has the same in Java for where {@link #isAvailable} says no: the
 * bytes are the same. It knows nothing of the packets that sections come in.
 *
 * <p>One end for one stream of chunks: {@link #start}, the sections, {@link #finish}; or {@link #open} and the sections. It holds
 * about 0.5 MB of native memory until it is closed, or collected as a backstop. Calls are serialized.
 */
public final class SectionCoder implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Runtime");

    /** Blocks in a layer and in a section, and bytes of light in a section. */
    public static final int LAYER = 256, SECTION = 4096, LIGHT = 2048;

    private static final class Library {
        static final boolean AVAILABLE = probe();
    }

    private static final class Cleaning {
        static final Cleaner CLEANER = Cleaner.create();
    }

    /** Owns the memory and its lock, so that the Cleaner does not hold on to the coder itself. */
    private static final class State implements Runnable {
        private long coder;

        @Override
        public synchronized void run() {
            long last = coder;
            coder = 0;
            if (last != 0) {
                nativeFree(last);
            }
        }

        long open() {
            if (coder == 0) {
                throw new IllegalStateException("the section coder is closed");
            }
            return coder;
        }
    }

    private final State state = new State();
    private final Cleaner.Cleanable cleanable;

    /** Whether there is a library for this computer. */
    public static boolean isAvailable() {
        return Library.AVAILABLE;
    }

    /** @throws IllegalStateException where {@link #isAvailable} says no */
    public static SectionCoder create() {
        if (!Library.AVAILABLE) {
            throw new IllegalStateException("there is no native section coder here: ask isAvailable first");
        }
        return new SectionCoder();
    }

    private SectionCoder() {
        cleanable = Cleaning.CLEANER.register(this, state);
        state.coder = nativeCreate();
        if (state.coder == 0) {
            throw new OutOfMemoryError("Celeris: no native memory for a section coder");
        }
    }

    /** Loads the library and sends a section through it, once. */
    private static boolean probe() {
        if (CelerisRuntime.isCompatModeForced()) {
            return false;
        }
        try {
            System.load(ZstdLibrary.path().toAbsolutePath().toString());
            try (SectionCoder there = new SectionCoder(); SectionCoder here = new SectionCoder()) {
                char[] palette = {3, 9, 4}, world = new char[LAYER + SECTION], back = new char[LAYER + SECTION];
                for (int i = 0; i < SECTION; i++) {
                    world[LAYER + i] = (char) (i * i % 7 % 3);
                }
                int[] counts = new int[3], again = new int[3];
                there.start();
                there.writeBlocks(world, LAYER, palette, 3, counts);
                byte[] coded = there.finish(0);
                here.open(coded, 0, coded.length);
                byte[] packed = new byte[SECTION / 2];
                if (!here.readBlocks(back, LAYER, palette, 3, again, 4, packed, 0)
                        || !java.util.Arrays.equals(world, back) || !java.util.Arrays.equals(counts, again)) {
                    throw new IllegalStateException("round trip mismatch");
                }
            }
            return true;
        } catch (Throwable t) {
            LOGGER.info("Celeris has no native section coder here: {}", LoadFailures.cause(t).toString());
            return false;
        }
    }

    /** Begins to write. */
    public void start() {
        synchronized (state) {
            nativeStart(state.open());
        }
        Reference.reachabilityFence(this);
    }

    /** Begins to read what {@link #finish} gave the other end. After its end come zeros. */
    public void open(byte[] in, int from, int size) {
        Objects.checkFromIndexSize(from, size, in.length);
        synchronized (state) {
            if (nativeOpen(state.open(), in, from, size) != 0) {
                throw new IllegalStateException("Celeris: " + size + " bytes could not be taken in");
            }
        }
        Reference.reachabilityFence(this);
    }

    /** Ends writing. @return what was written, after {@code before} bytes that are left free */
    public byte[] finish(int before) {
        if (before < 0) {
            throw new IllegalArgumentException("before " + before);
        }
        try {
            synchronized (state) {
                int size = nativeFinish(state.open());
                if (size < 0) {
                    throw new OutOfMemoryError("Celeris: no native memory for coded sections");
                }
                byte[] all = new byte[Math.addExact(before, size)];
                nativeTake(state.coder, all, before);
                return all;
            }
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    /**
     * Writes a section.
     *
     * @param world   from {@code from} on, the place in the palette of each block, which are replaced by the blocks themselves;
     *                before it, the blocks of the layer below
     * @param palette the blocks that there are, each once
     * @param size    how many
     * @param counts  gets how often each place came
     * @throws IllegalArgumentException if a place is not in the palette. Then nothing has been written
     */
    public void writeBlocks(char[] world, int from, char[] palette, int size, int[] counts) {
        checkBlocks(world, from, palette, size, counts);
        synchronized (state) {
            if (nativeWriteBlocks(state.open(), world, from, palette, size, counts) != 0) {
                throw new IllegalArgumentException("a block that is not in the palette");
            }
        }
        Reference.reachabilityFence(this);
    }

    /**
     * Reads what {@link #writeBlocks} wrote.
     *
     * @param bits for each place in {@code out}, 4 to 8: as many whole places as fit in each big-endian long, as in the game
     * @return false if the data is damaged. Then nothing here has been changed, but the coder can no longer be used
     */
    public boolean readBlocks(char[] world, int from, char[] palette, int size, int[] counts, int bits, byte[] out, int at) {
        checkBlocks(world, from, palette, size, counts);
        if (bits < 4 || bits > 8) {
            throw new IllegalArgumentException(bits + " bits, not 4 to 8");
        }
        int each = 64 / bits;
        Objects.checkFromIndexSize(at, (SECTION + each - 1) / each * 8, out.length);
        try {
            synchronized (state) {
                return nativeReadBlocks(state.open(), world, from, palette, size, counts, bits, out, at) == 0;
            }
        } finally {
            Reference.reachabilityFence(this);
        }
    }

    private static void checkBlocks(char[] world, int from, char[] palette, int size, int[] counts) {
        checkWorld(world, from);
        if (size < 1 || size > 256) {
            throw new IllegalArgumentException("a palette of " + size + ", not 1 to 256");
        }
        Objects.checkFromIndexSize(0, size, palette.length);
        Objects.checkFromIndexSize(0, size, counts.length);
    }

    private static void checkWorld(char[] world, int from) {
        Objects.checkFromIndexSize(from - LAYER, LAYER + SECTION, world.length);
    }

    /** Below the next section of light it is dark. */
    public void ground() {
        synchronized (state) {
            nativeGround(state.open());
        }
        Reference.reachabilityFence(this);
    }

    /**
     * Writes the light of a section, which stands on the one before.
     *
     * @param sky   whether it is the light of the sky, or that of blocks
     * @param from  where the blocks of this section are in {@code world}, or -1 if it has none
     * @param light {@link #LIGHT} bytes from {@code at} on, two values in each
     */
    public void writeLight(boolean sky, char[] world, int from, byte[] light, int at) {
        light(true, sky, world, from, light, at);
    }

    /** Reads what {@link #writeLight} wrote. */
    public void readLight(boolean sky, char[] world, int from, byte[] light, int at) {
        light(false, sky, world, from, light, at);
    }

    private void light(boolean write, boolean sky, char[] world, int from, byte[] light, int at) {
        if (from != -1) {
            checkWorld(world, from);
        }
        Objects.checkFromIndexSize(at, LIGHT, light.length);
        synchronized (state) {
            int kind = sky ? 1 : 0;
            int wrong = write ? nativeWriteLight(state.open(), kind, world, from, light, at) : nativeReadLight(state.open(), kind, world, from, light, at);
            if (wrong != 0) {
                throw new IllegalStateException("Celeris: light could not be coded");
            }
        }
        Reference.reachabilityFence(this);
    }

    /** About what one holds. */
    public static long memory() {
        return 480 << 10;
    }

    /** Gives its memory back. Closing it again does nothing, and using it afterwards throws {@link IllegalStateException}. */
    @Override
    public void close() {
        cleanable.clean();
    }

    // celeris_section_coder.h says what each does.

    private static native long nativeCreate();

    private static native void nativeFree(long coder);

    private static native void nativeStart(long coder);

    private static native int nativeOpen(long coder, byte[] in, int from, int size);

    private static native int nativeFinish(long coder);

    private static native void nativeTake(long coder, byte[] out, int at);

    private static native int nativeWriteBlocks(long coder, char[] world, int from, char[] palette, int size, int[] counts);

    private static native int nativeReadBlocks(long coder, char[] world, int from, char[] palette, int size, int[] counts, int bits, byte[] out, int at);

    private static native void nativeGround(long coder);

    private static native int nativeWriteLight(long coder, int sky, char[] world, int from, byte[] light, int at);

    private static native int nativeReadLight(long coder, int sky, char[] world, int from, byte[] light, int at);
}
