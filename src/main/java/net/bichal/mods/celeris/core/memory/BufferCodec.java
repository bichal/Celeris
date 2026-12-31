package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Whole buffers through the local codec ({@link CelerisCodecs#compressionCodec()}: native zstd where it is
 * loaded, deflate otherwise), for files that this computer alone reads, such as a cache.
 *
 * <p>Nothing here throws: whatever goes wrong, the answer is {@code null}, and the caller keeps
 * the data as it was or makes it again.
 */
public final class BufferCodec {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/BufferCodec");
    private static final int COPY_CHUNK = 1 << 20;

    private BufferCodec() {
    }

    /**
     * {@code raw} compressed, or {@code null} when the codec fails or the result is not smaller.
     *
     * @param level on zstd's scale, 1 to 22; reading takes as long whatever it is
     */
    public static ByteBuffer compress(ByteBuffer raw, int level) {
        return compress(List.of(raw), raw.remaining(), level);
    }

    /**
     * {@link #compress(ByteBuffer, int)} of several buffers as if they were one, straight into the codec's input.
     *
     * @param length bytes of all of them together
     */
    public static ByteBuffer compress(List<ByteBuffer> parts, int length, int level) {
        try {
            MemoryBackend backend = CelerisRuntime.backend();
            CompressionCodec codec = CelerisCodecs.compressionCodec();
            long bound = codec.compressBound(length);
            long src = backend.allocate(length, 64);
            try {
                long dst = backend.allocate(bound, 64);
                try {
                    long offset = 0;
                    for (ByteBuffer part : parts) {
                        store(backend, src, offset, part);
                        offset += part.remaining();
                    }
                    if (offset != length) {
                        return null;
                    }
                    long written = codec.compress(backend, dst, bound, src, 0, length, level);
                    if (written <= 0 || written >= length) {
                        return null;
                    }
                    return load(backend, dst, Math.toIntExact(written));
                } finally {
                    backend.free(dst);
                }
            } finally {
                backend.free(src);
            }
        } catch (Throwable t) {
            LOGGER.debug("Not compressed", t);
            return null;
        }
    }

    /** The {@code rawLength} bytes {@code stored} was made from, or {@code null} if it does not decode. */
    public static ByteBuffer decompress(ByteBuffer stored, int rawLength) {
        try {
            MemoryBackend backend = CelerisRuntime.backend();
            CompressionCodec codec = CelerisCodecs.compressionCodec();
            int storedLength = stored.remaining();
            long src = backend.allocate(storedLength, 64);
            try {
                long dst = backend.allocate(rawLength, 64);
                try {
                    store(backend, src, 0, stored);
                    long written = codec.decompress(backend, dst, rawLength, src, 0, storedLength);
                    return written == rawLength ? load(backend, dst, rawLength) : null;
                } finally {
                    backend.free(dst);
                }
            } finally {
                backend.free(src);
            }
        } catch (Throwable t) {
            LOGGER.debug("Does not decompress", t);
            return null;
        }
    }

    /** Copies {@code from}'s remaining bytes into the allocation at {@code at}. */
    private static void store(MemoryBackend backend, long handle, long at, ByteBuffer from) {
        int length = from.remaining();
        if (from.hasArray()) {
            backend.copyFromHeap(handle, at, from.array(), from.arrayOffset() + from.position(), length);
            return;
        }
        ByteBuffer view = backend.copyView(handle, at, length);
        if (view != null) {
            view.put(0, from, from.position(), length);
            return;
        }
        byte[] chunk = HeapDeflate.state().in(Math.min(length, COPY_CHUNK));
        for (int offset = 0; offset < length; ) {
            int n = Math.min(chunk.length, length - offset);
            from.get(from.position() + offset, chunk, 0, n);
            backend.copyFromHeap(handle, at + offset, chunk, 0, n);
            offset += n;
        }
    }

    /** A direct little-endian buffer holding the first {@code length} bytes of the allocation. */
    private static ByteBuffer load(MemoryBackend backend, long handle, int length) {
        ByteBuffer out = ByteBuffer.allocateDirect(length).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer view = backend.copyView(handle, 0, length);
        if (view != null) {
            out.put(view).flip();
            return out;
        }
        byte[] chunk = HeapDeflate.state().in(Math.min(length, COPY_CHUNK));
        for (int offset = 0; offset < length; ) {
            int n = Math.min(chunk.length, length - offset);
            backend.copyToHeap(handle, offset, chunk, 0, n);
            out.put(chunk, 0, n);
            offset += n;
        }
        return out.flip();
    }
}
