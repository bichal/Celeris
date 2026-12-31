package net.bichal.mods.celeris.core.memory;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Deflate on heap arrays: through native libdeflate where there is one
 * ({@link NativeDeflate}), and otherwise through the JDK with per-thread
 * reusable state: one {@link Deflater} per level in use, one
 * {@link Inflater}, and scratch arrays. Creating a Deflater allocates and initializes about 256 KB of zlib
 * state, more than compressing a typical packet costs, so reusing them is the
 * main saving here. Used by {@code PayloadCompression} for the network format
 * and by {@link DeflateCompressionCodec}.
 *
 * <p>The format is the JDK's default zlib stream, so older peers read it and
 * vice versa. Deflaters and
 * Inflaters free their native memory through their own cleaners when a thread
 * (and so its state) goes away.
 */
public final class HeapDeflate {

    /** Scratch arrays larger than this are used once and dropped, not kept per thread. */
    private static final int MAX_RETAINED_SCRATCH = 1 << 20;

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private HeapDeflate() {
    }

    /**
     * Celeris's compression level knob is defined against zstd's 1-22 scale;
     * Deflater's is 0-9. Maps proportionally rather than clamping, so a
     * caller's "max compression" request (zstd level 22) still lands on
     * Deflater's actual max (9) instead of silently under-compressing.
     */
    @SuppressWarnings("MathClampMigration")
    public static int deflateLevel(int zstdLevel) {
        int clamped = Math.max(1, Math.min(22, zstdLevel));
        return Math.max(Deflater.BEST_SPEED, (clamped * Deflater.BEST_COMPRESSION + 11) / 22);
    }

    /**
     * Deflates {@code src} and returns the compressed bytes, or {@code null}
     * if they would not be smaller than the input. Gives zlib exactly
     * {@code src.length - 1} bytes of room, so incompressible input stops
     * early instead of being compressed in full only to be thrown away.
     *
     * @param deflateLevel 1 to 9, as Deflater's: see {@link #deflateLevel}
     */
    public static byte[] deflateIfSmaller(byte[] src, int deflateLevel) {
        if (deflateLevel < Deflater.BEST_SPEED || deflateLevel > Deflater.BEST_COMPRESSION) {
            throw new IllegalArgumentException("deflate level " + deflateLevel + " outside 1-9");
        }
        int limit = src.length - 1;
        if (limit <= 0) {
            return null;
        }
        State state = STATE.get();
        if (src.length >= NativeDeflate.MIN_COMPRESS_BYTES && NativeDeflate.available()) {
            byte[] out = state.out(limit);
            int written = NativeDeflate.compress(src, 0, src.length, out, 0, limit, deflateLevel);
            return written > 0 ? Arrays.copyOf(out, written) : null;
        }
        Deflater deflater = state.deflater(deflateLevel);
        try {
            deflater.setInput(src);
            byte[] out = state.out(limit);
            int written = finish(deflater, ByteBuffer.wrap(out, 0, limit));
            return written > 0 ? Arrays.copyOf(out, written) : null;
        } finally {
            deflater.reset();
        }
    }

    /** Compresses the rest of the input into {@code out}, from its position on. Returns how many bytes, or 0 if there is no room for them. */
    static int finish(Deflater deflater, ByteBuffer out) {
        int from = out.position();
        deflater.finish();
        while (!deflater.finished() && out.hasRemaining()) {
            if (deflater.deflate(out) == 0) {
                break;
            }
        }
        return deflater.finished() ? out.position() - from : 0;
    }

    /**
     * Inflates {@code src} into all of {@code dst}, requiring the stream to
     * decompress to exactly {@code dst.length} bytes.
     *
     * @throws IllegalStateException if the data is malformed, truncated, or longer than {@code dst}
     */
    public static void inflateExactly(byte[] src, byte[] dst) {
        if (NativeDeflate.available()) {
            int written = NativeDeflate.decompress(src, 0, src.length, dst, 0, dst.length);
            if (written == dst.length) {
                return;
            }
            // The JDK says what is wrong with it: truncated, too long or malformed.
        }
        State state = STATE.get();
        Inflater inflater = state.inflater();
        try {
            inflater.setInput(src);
            int written = inflateAll(state, ByteBuffer.wrap(dst));
            if (written != dst.length) {
                throw new IllegalStateException("Celeris deflate data is truncated: " + written + " of "
                        + dst.length + " declared bytes");
            }
        } finally {
            inflater.reset();
        }
    }

    /**
     * Decompresses the whole input of the state's inflater into {@code out}, from its position on, and returns how many bytes.
     *
     * @throws IllegalStateException if it is malformed or truncated, or there is no room for it
     */
    static int inflateAll(State state, ByteBuffer out) {
        Inflater inflater = state.inflater();
        int from = out.position();
        try {
            while (!inflater.finished() && out.hasRemaining()) {
                if (inflater.inflate(out) == 0) {
                    break;
                }
            }
            // Full with data left over, or the stream simply stops early. At its exact end, it only finishes when asked for more.
            if (!inflater.finished() && !out.hasRemaining() && inflater.inflate(state.probe, 0, 1) != 0) {
                throw new IllegalStateException("Celeris deflate data decompresses to more than the "
                        + (out.position() - from) + " bytes there is room for");
            }
        } catch (DataFormatException e) {
            throw new IllegalStateException("Celeris deflate decompression failed: malformed input", e);
        }
        if (!inflater.finished()) {
            throw new IllegalStateException("Celeris deflate data is truncated after " + (out.position() - from) + " bytes");
        }
        return out.position() - from;
    }

    static State state() {
        return STATE.get();
    }

    /** Per-thread deflate state. Not thread-safe; only ever reached through {@link #STATE}. */
    static final class State {
        private final Deflater[] deflaters = new Deflater[Deflater.BEST_COMPRESSION + 1];
        private Inflater inflater;
        final byte[] probe = new byte[1];
        private byte[] in = new byte[0];
        private byte[] out = new byte[0];

        /** A reset Deflater at {@code level}: one per level, so a level never has to change mid-stream. */
        Deflater deflater(int level) {
            Deflater d = deflaters[level];
            if (d == null) {
                d = new Deflater(level);
                deflaters[level] = d;
            }
            return d;
        }

        Inflater inflater() {
            if (inflater == null) {
                inflater = new Inflater();
            }
            return inflater;
        }

        byte[] in(int size) {
            if (size > MAX_RETAINED_SCRATCH) {
                return new byte[size];
            }
            return in = ensure(in, size);
        }

        byte[] out(int size) {
            if (size > MAX_RETAINED_SCRATCH) {
                return new byte[size];
            }
            return out = ensure(out, size);
        }

        private static byte[] ensure(byte[] bytes, int size) {
            return bytes.length >= size ? bytes : new byte[Integer.highestOneBit(Math.max(1, size - 1)) << 1];
        }
    }
}
