package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;

/**
 * Compresses/decompresses packet payloads through whichever {@link
 * CompressionCodec} {@link CelerisCodecs} selected (native zstd on the FFM
 * and Unsafe backends, deflate in compat mode) -- this class itself is codec-agnostic
 * and backend-agnostic, operating purely through {@link MemoryBackend}
 * handles. Not thread-safe: each instance reuses its scratch memory.
 */
public final class PacketPipeline implements AutoCloseable {

    private final int compressionThresholdBytes;
    private final int compressionLevel;
    private final MemoryBackend backend;
    private final CompressionCodec codec;

    // One each, so decoding never overwrites an EncodedFrame the caller still holds.
    private final Scratch encodeScratch = new Scratch();
    private final Scratch decodeScratch = new Scratch();

    public PacketPipeline(int compressionThresholdBytes, int compressionLevel) {
        this(compressionThresholdBytes, compressionLevel, CelerisRuntime.backend(), CelerisCodecs.compressionCodec());
    }

    public PacketPipeline(int compressionThresholdBytes, int compressionLevel, MemoryBackend backend, CompressionCodec codec) {
        this.compressionThresholdBytes = compressionThresholdBytes;
        this.compressionLevel = compressionLevel;
        this.backend = backend;
        this.codec = codec;
    }

    /** Compresses only if it actually helps; below the threshold, or if compression didn't shrink the payload, returns the input unchanged with {@code compressed=false}. */
    public EncodedFrame encodeOutbound(long payloadHandle, long payloadOffset, long payloadSize) {
        if (payloadSize < compressionThresholdBytes) {
            return new EncodedFrame(payloadHandle, payloadOffset, payloadSize, false);
        }

        long bound = codec.compressBound(payloadSize);
        long dstHandle = encodeScratch.atLeast(bound);
        long written = codec.compress(backend, dstHandle, bound, payloadHandle, payloadOffset, payloadSize, compressionLevel);

        if (written >= payloadSize) {
            return new EncodedFrame(payloadHandle, payloadOffset, payloadSize, false);
        }
        return new EncodedFrame(dstHandle, 0L, written, true);
    }

    /**
     * Reverses {@link #encodeOutbound}; {@code compressed} and {@code knownDecompressedSize} must be whatever the encoding side reported.
     *
     * @throws IllegalStateException if the frame is malformed or does not decompress to exactly {@code knownDecompressedSize} bytes
     */
    public DecodedFrame decodeInbound(long frameHandle, long frameOffset, long frameSize, boolean compressed, long knownDecompressedSize) {
        if (!compressed) {
            return new DecodedFrame(frameHandle, frameOffset, frameSize);
        }

        long dstHandle = decodeScratch.atLeast(knownDecompressedSize);
        long written = codec.decompress(backend, dstHandle, knownDecompressedSize, frameHandle, frameOffset, frameSize);
        if (written != knownDecompressedSize) {
            throw new IllegalStateException("Celeris frame decompressed to " + written + " bytes instead of "
                    + knownDecompressedSize);
        }
        return new DecodedFrame(dstHandle, 0L, written);
    }

    @Override
    public void close() {
        encodeScratch.free();
        decodeScratch.free();
    }

    /** A buffer that grows to the largest size asked of it. */
    private final class Scratch {

        private static final long ALIGNMENT_BYTES = 64L;

        /** 0: nothing allocated. */
        private long handle;
        private long capacity;

        long atLeast(long bytes) {
            if (handle == 0L || capacity < bytes) {
                long grown = Math.max(bytes, capacity << 1);
                free();
                handle = backend.allocate(grown, ALIGNMENT_BYTES);
                capacity = grown;
            }
            return handle;
        }

        void free() {
            backend.free(handle);
            handle = 0L;
            capacity = 0L;
        }
    }

    /**
     * Result of {@link #encodeOutbound}. {@code handle}/{@code offset} point at scratch
     * memory owned by this pipeline when {@code compressed} is true -- valid only until
     * the next {@code encodeOutbound} call on the same instance, so copy out (as
     * {@code PayloadCompression} does) before calling again.
     */
    public record EncodedFrame(long handle, long offset, long size, boolean compressed) {
    }

    /**
     * Result of {@link #decodeInbound}. Same scratch-memory lifetime caveat as {@link
     * EncodedFrame} applies here for the decompressed case.
     */
    public record DecodedFrame(long handle, long offset, long size) {
    }
}
