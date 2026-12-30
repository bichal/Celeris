package net.bichal.mods.celeris.core.memory;

import java.nio.ByteBuffer;

/**
 * zstd streams through the JNI entry points compiled into Celeris's libzstd
 * ({@code native/zstd/celeris_zstd_stream_jni.c}). Loading the class loads the
 * library and fails with an {@link UnsatisfiedLinkError} where there is none;
 * {@link StreamCompression} catches that. Contexts are freed through {@link ZstdJniBinding}.
 * Buffers have to be direct, and nothing here checks its arguments.
 */
final class ZstdStreamJniBinding {

    static {
        System.load(ZstdLibrary.path().toAbsolutePath().toString());
    }

    private ZstdStreamJniBinding() {
    }

    /** @return 0 when out of memory, or if zstd refuses a parameter */
    static native long nativeCreateCompressor(int level, int windowLog);

    static native long nativeCreateDecompressor(int maxWindowLog);

    static native long nativeCompressorSize(long compressor);

    static native long nativeDecompressorSize(long decompressor);

    /** @return the bytes read times 2^32 plus the bytes written, or zstd's error as a negative number */
    static native long nativeCompress(long compressor, ByteBuffer src, int srcOffset, int srcSize,
                                      ByteBuffer dst, int dstOffset, int dstCapacity);

    /** @return as {@link #nativeCompress} */
    static native long nativeDecompress(long decompressor, ByteBuffer src, int srcOffset, int srcSize,
                                        ByteBuffer dst, int dstOffset, int dstCapacity);
}
