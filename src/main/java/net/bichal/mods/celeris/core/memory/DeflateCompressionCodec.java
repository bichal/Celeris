package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;

import java.nio.ByteBuffer;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Deflate codec: the network format ({@link CelerisCodecs#wireCodec()}) and
 * the local fallback when native zstd is unavailable. Uses native libdeflate
 * ({@link NativeDeflate}) where the library loads and the backend has raw
 * addresses. Without it, it needs no preview features, no incubator modules
 * and no library of Celeris's own, only {@code java.util.zip} (native zlib
 * inside the JDK).
 *
 * <p>Deflaters and Inflaters are reused per thread ({@link HeapDeflate}), and
 * when the backend offers {@link MemoryBackend#byteBuffer} views (the heap
 * backend's direct buffers) zlib reads and writes that memory directly; on
 * FFM and Unsafe the data goes through per-thread scratch arrays instead,
 * still without allocating per call.
 *
 * <p>Not interchangeable with {@link ZstdCompressionCodec}: each reads only
 * its own format. A running instance picks one local codec for its whole
 * lifetime, and the network always uses deflate, so the two never meet.
 */
final class DeflateCompressionCodec implements CompressionCodec {

    @Override
    public long compressBound(long srcSize) {
        // zlib's deflateBound for the default zlib wrapper is a little under
        // srcLen + srcLen/1000 + 12; rounded up generously, since callers only
        // need an upper bound to size a buffer.
        return srcSize + (srcSize / 1000) + 64;
    }

    @Override
    public long compress(MemoryBackend backend, long dstHandle, long dstCapacity, long srcHandle, long srcOffset, long srcSize, int level) {
        int srcLength = Math.toIntExact(srcSize);
        int capacity = (int) Math.min(dstCapacity, Integer.MAX_VALUE);
        if (srcLength >= NativeDeflate.MIN_COMPRESS_BYTES && NativeDeflate.available()) {
            long src = backend.rawAddress(srcHandle, srcOffset, srcLength);
            long dst = backend.rawAddress(dstHandle, 0L, capacity);
            if (src != 0L && dst != 0L) {
                int written = NativeDeflate.compress(src, srcLength, dst, capacity, HeapDeflate.deflateLevel(level));
                if (written == 0) {
                    throw overflow(dstCapacity, srcSize);
                }
                return written;
            }
        }
        HeapDeflate.State state = HeapDeflate.state();
        Deflater deflater = state.deflater(HeapDeflate.deflateLevel(level));
        try {
            ByteBuffer srcView = backend.byteBuffer(srcHandle, srcOffset, srcLength);
            if (srcView != null) {
                deflater.setInput(srcView);
            } else {
                byte[] in = state.in(srcLength);
                backend.copyToHeap(srcHandle, srcOffset, in, 0, srcLength);
                deflater.setInput(in, 0, srcLength);
            }
            ByteBuffer dstView = backend.byteBuffer(dstHandle, 0L, capacity);
            int written;
            if (dstView != null) {
                written = HeapDeflate.finish(deflater, dstView);
            } else {
                byte[] out = state.out(capacity);
                written = HeapDeflate.finish(deflater, ByteBuffer.wrap(out, 0, capacity));
                backend.copyFromHeap(dstHandle, 0L, out, 0, written);
            }
            if (written == 0) {
                throw overflow(dstCapacity, srcSize);
            }
            return written;
        } finally {
            deflater.reset(); // also drops the reference to the input buffer
        }
    }

    private static IllegalStateException overflow(long dstCapacity, long srcSize) {
        return new IllegalStateException("Celeris deflate output overflowed the destination buffer (capacity="
                + dstCapacity + ", srcSize=" + srcSize + ")");
    }

    @Override
    public long decompress(MemoryBackend backend, long dstHandle, long dstCapacity, long srcHandle, long srcOffset, long srcSize) {
        int srcLength = Math.toIntExact(srcSize);
        int capacity = (int) Math.min(dstCapacity, Integer.MAX_VALUE);
        if (NativeDeflate.available()) {
            long src = backend.rawAddress(srcHandle, srcOffset, srcLength);
            long dst = backend.rawAddress(dstHandle, 0L, capacity);
            if (src != 0L && dst != 0L) {
                int written = NativeDeflate.decompress(src, srcLength, dst, capacity);
                if (written >= 0) {
                    return written;
                }
                // The JDK says what is wrong with it: truncated, too long or malformed.
            }
        }
        HeapDeflate.State state = HeapDeflate.state();
        Inflater inflater = state.inflater();
        try {
            ByteBuffer srcView = backend.byteBuffer(srcHandle, srcOffset, srcLength);
            if (srcView != null) {
                inflater.setInput(srcView);
            } else {
                byte[] in = state.in(srcLength);
                backend.copyToHeap(srcHandle, srcOffset, in, 0, srcLength);
                inflater.setInput(in, 0, srcLength);
            }

            ByteBuffer dstView = backend.byteBuffer(dstHandle, 0L, capacity);
            if (dstView != null) {
                return HeapDeflate.inflateAll(state, dstView);
            }
            byte[] out = state.out(capacity);
            int written = HeapDeflate.inflateAll(state, ByteBuffer.wrap(out, 0, capacity));
            backend.copyFromHeap(dstHandle, 0L, out, 0, written);
            return written;
        } finally {
            inflater.reset();
        }
    }

    @Override
    public String name() {
        return "deflate";
    }
}
