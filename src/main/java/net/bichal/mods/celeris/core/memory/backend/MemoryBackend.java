package net.bichal.mods.celeris.core.memory.backend;

import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;

/**
 * Abstracts the off-heap storage primitive Celeris builds on, so the rest of
 * the engine (MemoryBus, PacketPipeline, MpscRingBuffer) never
 * references {@code java.lang.foreign.MemorySegment} directly and can run on
 * any backend transparently.
 *
 * <p>Allocations are identified by an opaque {@code long} handle rather than
 * a shared segment type -- this keeps every accessor a flat array-index +
 * primitive-op sequence for every implementation, with no boxing and no
 * virtual dispatch through a common "segment" object on the hot path
 * (publish/consume in {@code MpscRingBuffer} calls these every item).
 *
 * <p>The backend is shared by the whole JVM, so {@link #allocate} and {@link
 * #free} must be safe to call from any thread at any time. Accessors on an
 * allocated handle follow whatever concurrency contract the caller establishes
 * (e.g. MpscRingBuffer's acquire/release discipline) -- the backend itself adds
 * no additional synchronization, and freeing an allocation another thread may
 * still be using is a bug of the caller.
 */
public interface MemoryBackend extends AutoCloseable {

    /**
     * Allocates a zeroed region of {@code byteSize} bytes, aligned to {@code alignment} (a power of two).
     *
     * @return the handle that names it, always positive: 0 can stand for "none"
     */
    long allocate(long byteSize, long alignment);

    /**
     * Releases the allocation behind {@code handle}. The FFM and Unsafe backends
     * reclaim the memory at once; the heap (compat) backend drops its reference and
     * leaves the direct buffer to the garbage collector, so under
     * {@code -XX:+DisableExplicitGC} heavy allocate/free churn can exhaust direct
     * memory. Any access through a freed handle is a caller bug, and fails with
     * {@code IllegalStateException}; only the Unsafe backend cannot tell a free
     * that races the access itself, which can crash the JVM. Freeing twice, or
     * freeing 0, does nothing.
     */
    void free(long handle);

    byte getByte(long handle, long offset);

    void setByte(long handle, long offset, byte value);

    int getInt(long handle, long offset);

    void setInt(long handle, long offset, int value);

    long getLong(long handle, long offset);

    void setLong(long handle, long offset, long value);

    /**
     * Volatile/acquire read of a long -- establishes happens-before with a
     * matching {@link #setLongRelease}. Required for cross-thread
     * publish/consume protocols (e.g. {@code MpscRingBuffer}'s state
     * words); plain {@link #getLong}/{@link #setLong} give no such
     * guarantee and must not be used for that purpose.
     */
    long getLongAcquire(long handle, long offset);

    /** Volatile/release write of a long -- see {@link #getLongAcquire}. */
    void setLongRelease(long handle, long offset, long value);

    //* Accessors (default-implemented so third-party backends keep
    //* compiling). The shipped backends override every one of these with a
    //* direct path; the defaults are correct but compose from the primitive
    //* accessors above.

    /** Acquire read of an int -- same contract as {@link #getLongAcquire}. */
    default int getIntAcquire(long handle, long offset) {
        int v = getInt(handle, offset);
        VarHandle.acquireFence();
        return v;
    }

    /** Release write of an int -- same contract as {@link #setLongRelease}. */
    default void setIntRelease(long handle, long offset, int value) {
        VarHandle.releaseFence();
        setInt(handle, offset, value);
    }

    default short getShort(long handle, long offset) {
        // Little-endian, matching JAVA_SHORT_UNALIGNED on every target platform.
        return (short) ((getByte(handle, offset) & 0xFF) | ((getByte(handle, offset + 1) & 0xFF) << 8));
    }

    default void setShort(long handle, long offset, short value) {
        setByte(handle, offset, (byte) value);
        setByte(handle, offset + 1, (byte) (value >>> 8));
    }

    default float getFloat(long handle, long offset) {
        return Float.intBitsToFloat(getInt(handle, offset));
    }

    default void setFloat(long handle, long offset, float value) {
        setInt(handle, offset, Float.floatToRawIntBits(value));
    }

    /** Sets {@code length} bytes starting at {@code offset} to {@code value}. */
    default void fill(long handle, long offset, long length, byte value) {
        for (long i = 0; i < length; i++) {
            setByte(handle, offset + i, value);
        }
    }

    /**
     * Raw native view of the allocation, if this backend has one: the FFM
     * backend returns its {@code java.lang.foreign.MemorySegment}; others
     * return {@code null}. Typed as {@code Object} so {@code main} never
     * names an FFM type -- callers (the SIMD lane bridge) cast inside their
     * own preview-compiled module.
     */
    default Object nativeSegment(long handle) {
        return null;
    }

    /**
     * Whether {@link #rawAddress} returns real addresses, so native code
     * (zstd, the physics kernel) can work on this backend's memory in place.
     * True for FFM and Unsafe, false for the heap fallback.
     */
    default boolean supportsRawAddress() {
        return false;
    }

    /**
     * Absolute native address of {@code [offset, offset + length)} inside the
     * allocation, after checking that range lies within it; {@code 0} when
     * {@link #supportsRawAddress()} is false. The address is valid only until
     * {@code handle} is freed, and native code using it is not covered by the
     * backend's liveness checks: the caller must keep the allocation alive for
     * the duration of the native call.
     *
     * @throws IndexOutOfBoundsException if the range falls outside the allocation
     */
    default long rawAddress(long handle, long offset, long length) {
        return 0L;
    }

    /**
     * A direct {@link ByteBuffer} view of {@code [offset, offset + length)},
     * sharing memory with the allocation (no copy), that JDK APIs such as
     * {@link java.util.zip.Deflater} accept; {@code null} if this backend
     * cannot produce one (Unsafe has no buffers, and FFM's shared-arena
     * buffers are refused by those APIs). Position 0, limit {@code length};
     * same lifetime rule as {@link #rawAddress}.
     */
    default ByteBuffer byteBuffer(long handle, long offset, int length) {
        return null;
    }

    /** Like {@link #byteBuffer}, but only for bulk copies. May be tied to a shared arena. */
    default ByteBuffer copyView(long handle, long offset, int length) {
        return byteBuffer(handle, offset, length);
    }

    void copyFromHeap(long handle, long dstOffset, byte[] src, int srcOffset, int length);

    void copyToHeap(long handle, long srcOffset, byte[] dst, int dstOffset, int length);

    /** Bulk copy between two allocations on this same backend. */
    void copy(long srcHandle, long srcOffset, long dstHandle, long dstOffset, long length);

    /** Human-readable name for logging/diagnostics (e.g. "FFM", "Heap (compat mode)"). */
    String name();

    @Override
    void close();
}
