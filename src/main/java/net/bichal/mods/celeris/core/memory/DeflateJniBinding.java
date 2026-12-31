package net.bichal.mods.celeris.core.memory;

/**
 * libdeflate through the JNI entry points compiled into Celeris's libzstd
 * ({@code native/zstd/celeris_deflate_jni.c}). Loading the class loads the
 * library and fails with an {@link UnsatisfiedLinkError} where there is none;
 * {@link NativeDeflate} catches that. Nothing here checks its arguments.
 */
final class DeflateJniBinding {

    static final int BAD_DATA = -1;
    static final int NO_SPACE = -2;

    static {
        ZstdLibrary.Jni.load();
    }

    private DeflateJniBinding() {
    }

    /** Major version times 1000 plus the minor one. */
    static native int nativeVersion();

    /** @param level 1 (fastest) to 9, as in zlib */
    static native long nativeCreateCompressor(int level);

    static native void nativeFreeCompressor(long compressor);

    static native long nativeCreateDecompressor();

    static native void nativeFreeDecompressor(long decompressor);

    /** @return bytes written, or 0 when they do not fit */
    static native long nativeCompress(long compressor, long src, long srcSize, long dst, long dstCapacity);

    /** @return the decompressed size, {@link #BAD_DATA} or {@link #NO_SPACE} */
    static native long nativeDecompress(long decompressor, long src, long srcSize, long dst, long dstCapacity);

    static native int nativeCompressArray(long compressor, byte[] src, int srcOffset, int srcSize,
                                          byte[] dst, int dstOffset, int dstCapacity);

    static native int nativeDecompressArray(long decompressor, byte[] src, int srcOffset, int srcSize,
                                            byte[] dst, int dstOffset, int dstCapacity);

    static native int nativeDecompressToAddress(long decompressor, byte[] src, int srcOffset, int srcSize,
                                                long dst, int dstCapacity);
}
