package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.util.LoadFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Objects;
import java.util.zip.Inflater;

/**
 * Deflate in zlib's format through native libdeflate: the same format as the
 * JDK's {@link java.util.zip.Deflater}, which every peer reads, 1.5 to 3 times
 * faster. Whole buffers only: libdeflate has no streams.
 *
 * <p>{@link #available()} is false where there is no native library, with
 * {@code -Dceleris.deflate=java} or in compat mode; callers then use the JDK.
 * Compressors and decompressors are pooled ({@link NativeContextPool}). Any
 * number of threads may call this.
 */
public final class NativeDeflate {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Runtime");

    /**
     * Inputs shorter than this go to the JDK: libdeflate clears its match tables
     * for every call, which costs more than it saves on a few hundred bytes.
     */
    public static final int MIN_COMPRESS_BYTES = 1024;

    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 9;

    private static final NativeContextPool[] COMPRESSORS = new NativeContextPool[MAX_LEVEL + 1];
    private static final NativeContextPool DECOMPRESSORS;
    private static final boolean AVAILABLE;

    static {
        for (int level = MIN_LEVEL; level <= MAX_LEVEL; level++) {
            int own = level;
            COMPRESSORS[level] = new NativeContextPool("libdeflate compressor", NativeContextPool.defaultCapacity(),
                    () -> DeflateJniBinding.nativeCreateCompressor(own), DeflateJniBinding::nativeFreeCompressor);
        }
        DECOMPRESSORS = new NativeContextPool("libdeflate decompressor", NativeContextPool.defaultCapacity(),
                DeflateJniBinding::nativeCreateDecompressor, DeflateJniBinding::nativeFreeDecompressor);
        AVAILABLE = probe();
    }

    private NativeDeflate() {
    }

    public static boolean available() {
        return AVAILABLE;
    }

    /** The most {@link #compress} can write for {@code size} bytes of input. */
    public static int bound(int size) {
        // libdeflate_zlib_compress_bound: stored blocks of 5,000 bytes and up, 5 bytes each, header and checksum.
        return Math.addExact(size, 5 * (size / 5_000 + 1) + 16);
    }

    /**
     * @param level {@link #MIN_LEVEL} to {@link #MAX_LEVEL}
     * @return bytes written, or 0 when the result does not fit
     */
    public static int compress(byte[] src, int srcOffset, int srcSize, byte[] dst, int dstOffset, int dstCapacity, int level) {
        Objects.checkFromIndexSize(srcOffset, srcSize, src.length);
        Objects.checkFromIndexSize(dstOffset, dstCapacity, dst.length);
        NativeContextPool pool = compressors(level);
        long compressor = pool.acquire();
        try {
            return checked(DeflateJniBinding.nativeCompressArray(compressor, src, srcOffset, srcSize, dst, dstOffset, dstCapacity));
        } finally {
            pool.release(compressor);
        }
    }

    /**
     * Between native addresses the caller answers for.
     *
     * @param level {@link #MIN_LEVEL} to {@link #MAX_LEVEL}
     * @return bytes written, or 0 when the result does not fit
     */
    public static int compress(long src, int srcSize, long dst, int dstCapacity, int level) {
        checkSizes(srcSize, dstCapacity);
        NativeContextPool pool = compressors(level);
        long compressor = pool.acquire();
        try {
            return (int) DeflateJniBinding.nativeCompress(compressor, src, srcSize, dst, dstCapacity);
        } finally {
            pool.release(compressor);
        }
    }

    private static NativeContextPool compressors(int level) {
        if (level < MIN_LEVEL || level > MAX_LEVEL) {
            throw new IllegalArgumentException("deflate level " + level + ", not " + MIN_LEVEL + " to " + MAX_LEVEL);
        }
        return COMPRESSORS[level];
    }

    /** What {@link #decompress} returns for malformed or truncated input. */
    public static final int BAD_DATA = DeflateJniBinding.BAD_DATA;
    /** What {@link #decompress} returns when the output is longer than its destination. */
    public static final int NO_SPACE = DeflateJniBinding.NO_SPACE;

    /** @return the decompressed size, {@link #BAD_DATA} or {@link #NO_SPACE} */
    public static int decompress(byte[] src, int srcOffset, int srcSize, byte[] dst, int dstOffset, int dstCapacity) {
        Objects.checkFromIndexSize(srcOffset, srcSize, src.length);
        Objects.checkFromIndexSize(dstOffset, dstCapacity, dst.length);
        long decompressor = DECOMPRESSORS.acquire();
        try {
            return checked(DeflateJniBinding.nativeDecompressArray(decompressor, src, srcOffset, srcSize, dst, dstOffset, dstCapacity));
        } finally {
            DECOMPRESSORS.release(decompressor);
        }
    }

    /** Like the address overload, with compressed input in a Java array. The caller owns the destination. */
    public static int decompress(byte[] src, int srcOffset, int srcSize, long dst, int dstCapacity) {
        Objects.checkFromIndexSize(srcOffset, srcSize, src.length);
        checkSizes(srcSize, dstCapacity);
        if (dst == 0) {
            throw new IllegalArgumentException("null destination");
        }
        long decompressor = DECOMPRESSORS.acquire();
        try {
            return checked(DeflateJniBinding.nativeDecompressToAddress(decompressor, src, srcOffset, srcSize, dst, dstCapacity));
        } finally {
            DECOMPRESSORS.release(decompressor);
        }
    }

    private static int checked(int written) {
        if (written < NO_SPACE) {
            throw new OutOfMemoryError("Celeris: could not access or copy a deflate array");
        }
        return written;
    }

    /**
     * Between native addresses the caller answers for.
     *
     * @return the decompressed size, {@link #BAD_DATA} or {@link #NO_SPACE}
     */
    public static int decompress(long src, int srcSize, long dst, int dstCapacity) {
        checkSizes(srcSize, dstCapacity);
        long decompressor = DECOMPRESSORS.acquire();
        try {
            return (int) DeflateJniBinding.nativeDecompress(decompressor, src, srcSize, dst, dstCapacity);
        } finally {
            DECOMPRESSORS.release(decompressor);
        }
    }

    /** A negative size would be an enormous one in native code. */
    private static void checkSizes(int srcSize, int dstCapacity) {
        if ((srcSize | dstCapacity) < 0) {
            throw new IllegalArgumentException("negative size: " + srcSize + " bytes into " + dstCapacity);
        }
    }

    /** Loads the library and has it and the JDK read each other, once. */
    private static boolean probe() {
        if (CelerisRuntime.isCompatModeForced() || "java".equals(System.getProperty("celeris.deflate"))) {
            LOGGER.info("Celeris deflate: the JDK's (asked for)");
            return false;
        }
        try {
            byte[] sample = new byte[4096];
            for (int i = 0; i < sample.length; i++) {
                sample[i] = (byte) (i * 7 % 61);
            }
            byte[] packed = new byte[bound(sample.length)];
            int size = compress(sample, 0, sample.length, packed, 0, packed.length, MIN_LEVEL);
            byte[] back = new byte[sample.length];
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(packed, 0, size);
                if (inflater.inflate(back) != back.length || !Arrays.equals(sample, back)) {
                    throw new IllegalStateException("the JDK does not read its output");
                }
            } finally {
                inflater.end();
            }
            Arrays.fill(back, (byte) 0);
            if (decompress(packed, 0, size, back, 0, back.length) != back.length || !Arrays.equals(sample, back)) {
                throw new IllegalStateException("round trip mismatch");
            }
            int version = DeflateJniBinding.nativeVersion();
            LOGGER.info("Celeris deflate: libdeflate {}.{} (native)", version / 1000, version % 1000);
            return true;
        } catch (Throwable t) {
            // No library for this platform, an older one without these entry points, or a broken one.
            LOGGER.info("Celeris deflate: the JDK's (no native one: {})", LoadFailures.cause(t).toString());
            COMPRESSORS[MIN_LEVEL].clear();
            DECOMPRESSORS.clear();
            return false;
        }
    }
}
