package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.util.LoadFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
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
 * A stream is for one thread at a time, and holds native memory until it is closed.
 */
public final class StreamCompression {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Runtime");

    /** How far back a stream may look, as a power of two: 1 KB to 8 MB. */
    public static final int MIN_WINDOW_LOG = 10, MAX_WINDOW_LOG = 23;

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
        return format == Format.DEFLATE || Zstd.AVAILABLE;
    }

    /**
     * @param level     1 (fastest) to 22 as zstd's, which deflate's 1 to 9 are taken from
     * @param windowLog how far back it looks, as a power of two. Memory is reserved for it on both ends
     */
    public static Compressor compressor(Format format, int level, int windowLog) {
        checkWindow(windowLog);
        if (level < 1 || level > 22) {
            throw new IllegalArgumentException("level " + level + ", not 1 to 22");
        }
        if (format == Format.DEFLATE) {
            return new JdkCompressor(HeapDeflate.deflateLevel(level));
        }
        requireZstd();
        return new ZstdStream(true, ZstdStreamJniBinding.nativeCreateCompressor(level, windowLog));
    }

    /** @param maxWindowLog the largest window accepted: a stream with a larger one is refused before memory is reserved for it */
    public static Decompressor decompressor(Format format, int maxWindowLog) {
        checkWindow(maxWindowLog);
        if (format == Format.DEFLATE) {
            return new JdkDecompressor();
        }
        requireZstd();
        return new ZstdStream(false, ZstdStreamJniBinding.nativeCreateDecompressor(maxWindowLog));
    }

    private static void checkWindow(int windowLog) {
        if (windowLog < MIN_WINDOW_LOG || windowLog > MAX_WINDOW_LOG) {
            throw new IllegalArgumentException("window log " + windowLog + ", not " + MIN_WINDOW_LOG + " to " + MAX_WINDOW_LOG);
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
        try (var out = new ZstdStream(true, ZstdStreamJniBinding.nativeCreateCompressor(3, 17));
             var in = new ZstdStream(false, ZstdStreamJniBinding.nativeCreateDecompressor(17))) {
            for (int piece = 0; piece < 2; piece++) {
                ByteBuffer sample = ByteBuffer.allocateDirect(4096), packed = ByteBuffer.allocateDirect(8192), back = ByteBuffer.allocateDirect(4096 + 1);
                for (int i = 0; i < sample.capacity(); i++) {
                    sample.put(i, (byte) (i * 7 % 61));
                }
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

        private final boolean compresses;
        private long context;

        ZstdStream(boolean compresses, long context) {
            if (context == 0L) {
                throw new OutOfMemoryError("Celeris: no native memory for a zstd stream");
            }
            this.compresses = compresses;
            this.context = context;
        }

        private long open() {
            if (context == 0L) {
                throw closed();
            }
            return context;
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
            long stream = open();
            if (dst.isReadOnly()) {
                throw new java.nio.ReadOnlyBufferException();
            }
            if (!src.isDirect() || !dst.isDirect()) {
                return copied(src, dst);
            }
            long done = compresses
                    ? ZstdStreamJniBinding.nativeCompress(stream, src, src.position(), src.remaining(), dst, dst.position(), dst.remaining())
                    : ZstdStreamJniBinding.nativeDecompress(stream, src, src.position(), src.remaining(), dst, dst.position(), dst.remaining());
            if (done < 0) {
                throw new IllegalStateException("Celeris zstd stream failed: " + ZstdCompressionCodec.errorName((int) -done) + " (zstd error " + -done + ")");
            }
            src.position(src.position() + (int) (done >>> 32));
            dst.position(dst.position() + (int) done);
            // Full to the last byte: whether there is more, only another call can tell.
            return !src.hasRemaining() && dst.hasRemaining();
        }

        /** Native code only reaches direct memory. */
        private boolean copied(ByteBuffer src, ByteBuffer dst) {
            ByteBuffer from = src.isDirect() ? src : ByteBuffer.allocateDirect(src.remaining()).put(src.duplicate()).flip();
            ByteBuffer to = dst.isDirect() ? dst : ByteBuffer.allocateDirect(dst.remaining());
            int start = from.position();
            boolean all = run(from, to);
            if (from != src) {
                src.position(src.position() + from.position() - start);
            }
            if (to != dst) {
                dst.put(to.flip());
            }
            return all;
        }

        @Override
        public long memory() {
            return compresses ? ZstdStreamJniBinding.nativeCompressorSize(open()) : ZstdStreamJniBinding.nativeDecompressorSize(open());
        }

        @Override
        public void close() {
            long last = context;
            context = 0L;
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

    private static final class JdkCompressor implements Compressor {

        private final Deflater deflater;
        private boolean closed;

        JdkCompressor(int level) {
            deflater = new Deflater(level, true);
        }

        @Override
        public boolean compress(ByteBuffer src, ByteBuffer dst) {
            if (closed) {
                throw closed();
            }
            deflater.setInput(src);
            while (dst.hasRemaining()) {
                deflater.deflate(dst, Deflater.SYNC_FLUSH);
                if (dst.hasRemaining()) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public long memory() {
            return 268 << 10; // zlib.h: (1 << 17) + (1 << 17), and a few more
        }

        @Override
        public void close() {
            closed = true;
            deflater.end();
        }
    }

    private static final class JdkDecompressor implements Decompressor {

        private final Inflater inflater = new Inflater(true);
        private boolean closed;

        @Override
        public boolean decompress(ByteBuffer src, ByteBuffer dst) {
            if (closed) {
                throw closed();
            }
            inflater.setInput(src);
            try {
                while (dst.hasRemaining()) {
                    if (inflater.inflate(dst) == 0 && dst.hasRemaining()) {
                        if (src.hasRemaining()) { // the stream says that it ends, or wants a dictionary
                            throw new IllegalStateException("Celeris deflate stream failed: malformed input");
                        }
                        return true;
                    }
                }
            } catch (DataFormatException e) {
                throw new IllegalStateException("Celeris deflate stream failed: malformed input", e);
            }
            return false;
        }

        @Override
        public long memory() {
            return 44 << 10;
        }

        @Override
        public void close() {
            closed = true;
            inflater.end();
        }
    }

    private static IllegalStateException closed() {
        return new IllegalStateException("this stream has been closed");
    }
}
