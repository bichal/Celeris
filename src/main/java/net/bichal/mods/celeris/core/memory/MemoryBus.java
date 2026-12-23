package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.core.memory.backend.CelerisRuntime;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import net.bichal.mods.celeris.util.math.BranchlessTables;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns a set of memory "channels", each an allocation on whichever
 * {@link MemoryBackend} {@link CelerisRuntime} selected for this JVM (FFM,
 * Unsafe, or the pure-Java heap fallback). Callers address channels by an
 * opaque {@code int} id and never see the backend directly.
 *
 * <p>Channels may be opened and closed from any thread. Closing one that
 * another thread is still reading or writing is a bug of the caller, as with
 * {@link MemoryBackend#free}.
 */
public final class MemoryBus implements AutoCloseable {

    private static final long DEFAULT_CHANNEL_BYTES = 1L << 20;
    private static final long CHANNEL_ALIGNMENT_BYTES = 64L;

    private final MemoryBackend backend;
    private final ConcurrentHashMap<Integer, Long> channelHandles = new ConcurrentHashMap<>();
    private final AtomicInteger channelIdGenerator = new AtomicInteger();
    private volatile boolean closed;

    public MemoryBus() {
        this(CelerisRuntime.backend());
    }

    public MemoryBus(MemoryBackend backend) {
        this.backend = backend;
    }

    /** @throws IllegalStateException if the bus is closed */
    public int openChannel(long byteSize) {
        if (byteSize <= 0 || byteSize > Long.MAX_VALUE - CHANNEL_ALIGNMENT_BYTES) {
            throw new IllegalArgumentException("channel size out of range: " + byteSize);
        }
        long alignedSize = BranchlessTables.alignUp(byteSize, CHANNEL_ALIGNMENT_BYTES);
        int id = channelIdGenerator.getAndIncrement();
        channelHandles.put(id, backend.allocate(alignedSize, CHANNEL_ALIGNMENT_BYTES));
        if (closed) {
            // Checked after the channel is in the map: close() frees it, or this does.
            closeChannel(id);
            throw new IllegalStateException("Celeris memory bus is closed");
        }
        return id;
    }

    public int openChannel() {
        return openChannel(DEFAULT_CHANNEL_BYTES);
    }

    public MemoryBackend backend() {
        return backend;
    }

    private long handleOf(int channelId) {
        Long handle = channelHandles.get(channelId);
        if (handle == null) {
            throw new IllegalStateException("Unknown Celeris memory channel: " + channelId);
        }
        return handle;
    }

    /** Frees the channel's memory; does nothing if it is already closed. */
    public void closeChannel(int channelId) {
        Long handle = channelHandles.remove(channelId);
        if (handle != null) {
            backend.free(handle);
        }
    }

    public long readLong(int channelId, long offset) {
        return backend.getLong(handleOf(channelId), offset);
    }

    public void writeLong(int channelId, long offset, long value) {
        backend.setLong(handleOf(channelId), offset, value);
    }

    public void copyFromHeap(int channelId, long dstOffset, byte[] src, int srcOffset, int length) {
        backend.copyFromHeap(handleOf(channelId), dstOffset, src, srcOffset, length);
    }

    public void copyToHeap(int channelId, long srcOffset, byte[] dst, int dstOffset, int length) {
        backend.copyToHeap(handleOf(channelId), srcOffset, dst, dstOffset, length);
    }

    /** Frees every channel. The backend stays open: the whole JVM shares it. */
    @Override
    public void close() {
        closed = true;
        channelHandles.keySet().forEach(this::closeChannel);
    }
}
