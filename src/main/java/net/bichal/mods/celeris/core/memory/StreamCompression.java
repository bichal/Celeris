package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.util.LoadFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.Objects;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Compression that remembers: for a connection, or anything else whose pieces are read in the order they were written. Each
 * piece can be read as soon as it arrives, and is compressed against those before it, so that small ones which look like each
 * other take a fraction of what they do on their own.
 *
 * <pre>{@code
 * try (var out = StreamCompression.compressor(Format.ZSTD, 3, 18)) {
 *     while (!out.compress(piece, buffer)) {
 *         // buffer is full: make room in it
 *     }
 * }
 * }</pre>
 *
 * <p>Both ends have to use the same {@link Format}: {@link Format#DEFLATE} works everywhere, and {@link Format#ZSTD} where
 * {@link #isAvailable} says so. Neither says what is wrong with a stream after an error: both ends have to begin again.
 * A stream holds native memory until it is closed (or collected as a backstop), and serializes calls so concurrent use or
 * close cannot corrupt native state.
 */
public final class StreamCompression {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Runtime");

    /** How far back a stream may look, as a power of two: 1 KB to 8 MB. */
    public static final int MIN_WINDOW_LOG = 10, MAX_WINDOW_LOG = 23;

    /** Maximum temporary direct buffer size when copying heap buffers to or from native zstd. */
    private static final int BOUNCE_LIMIT = 256 << 10;

    public enum Format {
        /** Native zstd. */
        ZSTD,
        /** The JDK's, without header or checksum. It looks 32 KB back, whatever is asked for. */
        DEFLATE
    }

    /** One end of a stream. */
    public interface Stream extends AutoCloseable {

        /** Bytes of native memory it holds, about. */
        long memory();

        /** Gives its memory back. Closing it again does nothing, and using it afterwards throws {@link IllegalStateException}. */
        @Override
        void close();
    }

    public interface Compressor extends Stream {

        /**
         * Compresses what {@code src} has left into {@code dst}, all that the other end needs to have it back.
         *
         * @return whether that is all. If not, {@code dst} is full: call again with the rest of {@code src}, even if nothing is left of it
         */
        boolean compress(ByteBuffer src, ByteBuffer dst);
    }

    public interface Decompressor extends Stream {

        /**
         * Decompresses what {@code src} has left into {@code dst}.
         *
         * @return whether that is all. If not, {@code dst} is full: call again with the rest of {@code src}, even if nothing is left of it
         * @throws IllegalStateException if the data is damaged, or needs a larger window than this end allows
         */
        boolean decompress(ByteBuffer src, ByteBuffer dst);
    }

    private StreamCompression() {
    }

    private static final class Zstd {
        static final boolean AVAILABLE = probe();
    }

    /** Whether this computer can read and write a format. */
    public static boolean isAvailable(Format format) {
        Objects.requireNonNull(format, "format");
        return format == Format.DEFLATE || Zstd.AVAILABLE;
    }

    /**
     * @param level     1 (fastest) to 22 as zstd's, which deflate's 1 to 9 are taken from
     * @param windowLog how far back it looks, as a power of two. Memory is reserved for it on both ends
     */
    public static Compressor compressor(Format format, int level, int windowLog) {
        Objects.requireNonNull(format, "format");
        checkWindow(windowLog);
        if (level < 1 || level > 22) {
            throw new IllegalArgumentException("level " + level + ", not 1 to 22");
        }
        if (format == Format.DEFLATE) {
            return new JdkCompressor(HeapDeflate.deflateLevel(level));
        }
        requireZstd();
        return new ZstdStream(level, windowLog);
    }

    /** @param maxWindowLog the largest window accepted: a stream with a larger one is refused before memory is reserved for it */
    public static Decompressor decompressor(Format format, int maxWindowLog) {
        Objects.requireNonNull(format, "format");
        checkWindow(maxWindowLog);
        if (format == Format.DEFLATE) {
            return new JdkDecompressor();
        }
        requireZstd();
        return new ZstdStream(0, maxWindowLog);
    }

    private static void checkWindow(int windowLog) {
        if (windowLog < MIN_WINDOW_LOG || windowLog > MAX_WINDOW_LOG) {
            throw new IllegalArgumentException("window log " + windowLog + ", not " + MIN_WINDOW_LOG + " to " + MAX_WINDOW_LOG);
        }
    }

    private static void checkWritable(ByteBuffer src, ByteBuffer dst) {
        if (src == dst) {
            throw new IllegalArgumentException("src and dst must not be the same buffer");
        }
        if (dst.isReadOnly()) {
            throw new ReadOnlyBufferException();
        }
    }

    private static void requireZstd() {
        if (!Zstd.AVAILABLE) {
            throw new IllegalStateException("there is no native zstd here: ask isAvailable first");
        }
    }

    /** Loads the library and sends two pieces through it, once. */
    private static boolean probe() {
        if (CelerisRuntime.isCompatModeForced()) {
            return false;
        }
        try (var out = new ZstdStream(3, 17);
             var in = new ZstdStream(0, 17)) {
            ByteBuffer sample = ByteBuffer.allocateDirect(4096), packed = ByteBuffer.allocateDirect(8192), back = ByteBuffer.allocateDirect(4096 + 1);
            for (int i = 0; i < sample.capacity(); i++) {
                sample.put(i, (byte) (i * 7 % 61));
            }
            for (int piece = 0; piece < 2; piece++) {
                packed.clear();
                back.clear();
                if (!out.compress(sample, packed) || !in.decompress(packed.flip(), back) || !back.flip().equals(sample.rewind())) {
                    throw new IllegalStateException("round trip mismatch");
                }
            }
            return true;
        } catch (Throwable t) {
            // No library for this platform, an older one without these entry points, or a broken one.
            LOGGER.info("Celeris has no zstd streams here: {}", LoadFailures.cause(t).toString());
            return false;
        }
    }

    private static final class ZstdStream implements Compressor, Decompressor {

        /** Owns the native pointer and its lock so the Cleaner never references the outer stream or races with native calls. */
        private static final class State implements Runnable {
            final boolean compresses;
            long context;
            boolean failed;
            boolean pendingOut;
            ByteBuffer input, output;

            State(int level, int windowLog) {
                compresses = level != 0;
                context = compresses ? ZstdStreamJniBinding.nativeCreateCompressor(level, windowLog)
                        : ZstdStreamJniBinding.nativeCreateDecompressor(windowLog);
            }

            @Override
            public synchronized void run() {
                long last = context;
                context = 0L;
                input = output = null;
                if (last == 0L) {
                    return;
                }
                if (compresses) {
                    ZstdJniBinding.INSTANCE.freeCCtx(last);
                } else {
                    ZstdJniBinding.INSTANCE.freeDCtx(last);
                }
            }
        }

        private final State state;
        private final Cleaner.Cleanable cleanable;

        ZstdStream(int level, int windowLog) {
            state = new State(level, windowLog);
            if (state.context == 0L) {
                throw new OutOfMemoryError("Celeris: no native memory for a zstd stream");
            }
            try {
                this.cleanable = ZstdLibrary.register(this, state);
            } catch (Throwable t) {
                state.run();
                throw t;
            }
        }

        private long open() {
            if (state.context == 0L) {
                throw closed();
            }
            return state.context;
        }

        @Override
        public boolean compress(ByteBuffer src, ByteBuffer dst) {
            return run(src, dst);
        }

        @Override
        public boolean decompress(ByteBuffer src, ByteBuffer dst) {
            return run(src, dst);
        }

        private boolean run(ByteBuffer src, ByteBuffer dst) {
            Objects.requireNonNull(src, "src");
            Objects.requireNonNull(dst, "dst");
            try {
                synchronized (state) {
                    long stream = open();
                    checkWritable(src, dst);
                    if (state.failed) {
                        throw failed();
                    }
                    if (!dst.hasRemaining()) {
                        return false;
                    }
                    if (!state.compresses && !src.hasRemaining() && !state.pendingOut) {
                        return true;
                    }
                    if (!src.isDirect() || !dst.isDirect()) {
                        return copied(stream, src, dst);
                    }
                    return step(stream, src, dst);
                }
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        private boolean step(long stream, ByteBuffer src, ByteBuffer dst) {
            long done = state.compresses
                    ? ZstdStreamJniBinding.nativeCompress(stream, src, src.position(), src.remaining(), dst, dst.position(), dst.remaining())
                    : ZstdStreamJniBinding.nativeDecompress(stream, src, src.position(), src.remaining(), dst, dst.position(), dst.remaining());
            if (done < 0) {
                state.failed = true;
                int code = (int) -done;
                throw new IllegalStateException("Celeris zstd stream failed: " + ZstdCompressionCodec.errorName(code) + " (zstd error " + code + ")");
            }
            src.position(src.position() + (int) (done >>> 32));
            dst.position(dst.position() + (int) done);
            // Full to the last byte: whether there is more, only another call can tell.
            boolean all = !src.hasRemaining() && dst.hasRemaining();
            state.pendingOut = !all;
            return all;
        }

        private static ByteBuffer scratch(ByteBuffer old, int size) {
            int need = Math.min(size, BOUNCE_LIMIT);
            if (old != null && old.capacity() >= need) {
                return old;
            }
            return ByteBuffer.allocateDirect(Integer.highestOneBit(Math.max(255, need - 1)) << 1);
        }

        /** Keep only our own direct buffers. Callers can change buffers on every retry. */
        private boolean copied(long stream, ByteBuffer src, ByteBuffer dst) {
            int origSrcPos = src.position(), origDstPos = dst.position();
            ByteBuffer from = src.isDirect() ? src : (state.input = scratch(state.input, src.remaining())).clear().limit(0);
            ByteBuffer to = dst.isDirect() ? dst : (state.output = scratch(state.output, dst.remaining()));
            try {
                boolean all;
                do {
                    if (from != src && !from.hasRemaining() && src.hasRemaining()) {
                        int take = Math.min(src.remaining(), from.capacity());
                        from.clear().limit(take).put(0, src, src.position(), take);
                        src.position(src.position() + take);
                    }
                    if (to != dst) {
                        to.clear().limit(Math.min(dst.remaining(), to.capacity()));
                    }
                    int fromRemBefore = from.remaining();
                    int toPosBefore = to.position();
                    all = step(stream, from, to);
                    int wrote = to.position() - toPosBefore;
                    if (to != dst) {
                        dst.put(to.flip());
                    }
                    if (!all && from.remaining() == fromRemBefore && wrote == 0) {
                        break;
                    }
                } while (dst.hasRemaining() && (!all || src.hasRemaining()));
                if (from != src && from.hasRemaining()) {
                    src.position(src.position() - from.remaining());
                }
                boolean finished = !src.hasRemaining() && dst.hasRemaining() && all;
                state.pendingOut = !finished;
                return finished;
            } catch (RuntimeException | Error e) {
                src.position(origSrcPos);
                dst.position(origDstPos);
                throw e;
            }
        }

        @Override
        public long memory() {
            try {
                synchronized (state) {
                    long stream = open();
                    long bytes = state.compresses
                            ? ZstdStreamJniBinding.nativeCompressorSize(stream)
                            : ZstdStreamJniBinding.nativeDecompressorSize(stream);
                    return bytes + (state.input == null ? 0 : state.input.capacity())
                            + (state.output == null ? 0 : state.output.capacity());
                }
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        @Override
        public void close() {
            cleanable.clean();
        }
    }

    private static final class JdkCompressor implements Compressor {

        /** With less room than this, a flush may never come to its end: it begins again each time that it was cut short. */
        private static final int ROOM = 64;

        private final Deflater deflater;
        /** For destinations with less room: from {@code restAt} on, what has not been given out yet. */
        private byte[] rest;
        private int restAt, restEnd;
        /** Whether nothing comes after the rest. */
        private boolean restIsAll;
        private boolean closed;

        JdkCompressor(int level) {
            deflater = new Deflater(level, true);
        }

        @Override
        public synchronized boolean compress(ByteBuffer src, ByteBuffer dst) {
            Objects.requireNonNull(src, "src");
            Objects.requireNonNull(dst, "dst");
            if (closed) {
                throw closed();
            }
            checkWritable(src, dst);
            if (!dst.hasRemaining()) {
                return false;
            }
            if (restAt < restEnd) {
                giveRest(dst);
                if (restAt < restEnd) {
                    return false;
                }
                if (restIsAll && !src.hasRemaining()) {
                    return true;
                }
            }
            deflater.setInput(src);
            while (dst.remaining() >= ROOM) {
                deflater.deflate(dst, Deflater.SYNC_FLUSH);
                if (dst.hasRemaining()) {
                    return true;
                }
            }
            while (dst.hasRemaining()) {
                if (rest == null) {
                    rest = new byte[4 * ROOM];
                }
                restAt = 0;
                restEnd = deflater.deflate(rest, 0, rest.length, Deflater.SYNC_FLUSH);
                restIsAll = restEnd < rest.length;
                giveRest(dst);
                if (restIsAll && restAt == restEnd) {
                    return true;
                }
            }
            return false;
        }

        private void giveRest(ByteBuffer dst) {
            int size = Math.min(dst.remaining(), restEnd - restAt);
            dst.put(rest, restAt, size);
            restAt += size;
        }

        @Override
        public synchronized long memory() {
            if (closed) {
                throw closed();
            }
            return 268 << 10; // zlib.h: (1 << 17) + (1 << 17), and a few more
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            deflater.end();
        }
    }

    private static final class JdkDecompressor implements Decompressor {

        private final Inflater inflater = new Inflater(true);
        private boolean closed;
        private boolean failed;

        @Override
        public synchronized boolean decompress(ByteBuffer src, ByteBuffer dst) {
            Objects.requireNonNull(src, "src");
            Objects.requireNonNull(dst, "dst");
            if (closed) {
                throw closed();
            }
            checkWritable(src, dst);
            if (failed) {
                throw failed();
            }
            if (!dst.hasRemaining()) {
                return false;
            }
            int origSrcPos = src.position(), origDstPos = dst.position();
            inflater.setInput(src);
            try {
                while (dst.hasRemaining()) {
                    // With room left, zlib has drained its output. No empty probe call is needed.
                    int written = inflater.inflate(dst);
                    if (dst.hasRemaining() && (written == 0 || !src.hasRemaining())) {
                        if (src.hasRemaining() || inflater.finished() || inflater.needsDictionary()) {
                            failed = true;
                            src.position(origSrcPos);
                            dst.position(origDstPos);
                            throw new IllegalStateException("Celeris deflate stream failed: malformed input");
                        }
                        return true;
                    }
                }
            } catch (DataFormatException e) {
                failed = true;
                src.position(origSrcPos);
                dst.position(origDstPos);
                throw new IllegalStateException("Celeris deflate stream failed: malformed input", e);
            }
            return false;
        }

        @Override
        public synchronized long memory() {
            if (closed) {
                throw closed();
            }
            return 44 << 10;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            inflater.end();
        }
    }

    private static IllegalStateException closed() {
        return new IllegalStateException("this stream has been closed");
    }

    private static IllegalStateException failed() {
        return new IllegalStateException("Celeris stream failed earlier: start a new one");
    }
}
