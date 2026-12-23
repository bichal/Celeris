package net.bichal.mods.celeris.core.memory.backend;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/**
 * Fast path: backs every handle with a real {@link MemorySegment}, each in
 * its own shared {@link Arena} so {@link #free} reclaims memory immediately.
 * Only constructed after {@code CelerisRuntime} has confirmed FFM is
 * actually usable on this JVM -- this class assumes {@code java.lang.foreign}
 * is available and makes no attempt to degrade gracefully itself.
 *
 * <p>Accessors are lock-free: one volatile array read plus an acquire
 * element read to resolve the handle, then a direct {@code MemorySegment}
 * access. Only allocate/free/close synchronize.
 */
@SuppressWarnings({"Since15", "preview", "RedundantSuppression"})
public final class FfmMemoryBackend implements MemoryBackend {

    // Aligned layouts (not the _UNALIGNED variants used elsewhere) specifically
    // because VarHandle.getAcquire/setRelease require natural alignment;
    // callers needing acquire/release semantics (MpscRingBuffer's state
    // words) always allocate/index those offsets at natural alignment.
    //? >=25 {
    /*private static final VarHandle LONG_ACQUIRE_RELEASE_HANDLE =
            ValueLayout.JAVA_LONG.varHandle();
    private static final VarHandle INT_ACQUIRE_RELEASE_HANDLE =
            ValueLayout.JAVA_INT.varHandle();*/
    //?} else {
    private static final VarHandle LONG_ACQUIRE_RELEASE_HANDLE =
            MethodHandles.memorySegmentViewVarHandle(ValueLayout.JAVA_LONG);
    private static final VarHandle INT_ACQUIRE_RELEASE_HANDLE =
            MethodHandles.memorySegmentViewVarHandle(ValueLayout.JAVA_INT);
    //?}

    // Handle table (see HandleSlots). Each handle owns its own shared Arena
    // (parallel `arenas` array) so free() reclaims memory eagerly and any late
    // access through a freed handle fails fast with IllegalStateException
    // instead of silently reading dead memory.
    //
    // Readers never lock: `table` is a volatile reference to arrays that are
    // only ever published whole (copy-on-grow). Element stores go through a
    // release-mode VarHandle, and reads through an acquire one, so a reader
    // that observes a new segment also observes its generation. allocate/free
    // are rare and serialize on `tableLock`; they never block readers.
    private static final VarHandle SEGMENT_ELEMENT =
            MethodHandles.arrayElementVarHandle(MemorySegment[].class);

    /** Segments and generations published together, so one volatile read sees a consistent pair. */
    private record Table(MemorySegment[] segments, int[] generations) {
    }

    private volatile Table table = new Table(
            new MemorySegment[HandleSlots.INITIAL_CAPACITY], new int[HandleSlots.INITIAL_CAPACITY]);
    private Arena[] arenas = new Arena[HandleSlots.INITIAL_CAPACITY];
    private final HandleSlots slots = new HandleSlots();
    private final Object tableLock = new Object();
    private boolean closed;

    @Override
    public long allocate(long byteSize, long alignment) {
        Arena arena = Arena.ofShared();
        try {
            return register(arena, arena.allocate(byteSize, alignment));
        } catch (Throwable t) {
            arena.close(); // out of memory, or the backend is closed
            throw t;
        }
    }

    private long register(Arena arena, MemorySegment segment) {
        synchronized (tableLock) {
            if (closed) {
                throw new IllegalStateException("FfmMemoryBackend is closed");
            }
            int slot = slots.peek();
            Table t = table;
            if (slot >= t.segments().length) {
                int newLen = t.segments().length << 1;
                Table grown = new Table(Arrays.copyOf(t.segments(), newLen), Arrays.copyOf(t.generations(), newLen));
                arenas = Arrays.copyOf(arenas, newLen);
                table = t = grown; // volatile publish of the whole table
            }
            slots.take();
            int generation = HandleSlots.nextGeneration(t.generations()[slot]);
            arenas[slot] = arena;
            t.generations()[slot] = generation;
            // Release store orders the generation write before the segment becomes visible.
            SEGMENT_ELEMENT.setRelease(t.segments(), slot, segment);
            return HandleSlots.handle(slot, generation);
        }
    }

    @Override
    public void free(long handle) {
        int slot = HandleSlots.slot(handle);
        Arena arena;
        synchronized (tableLock) {
            Table t = table;
            if (slot < 0 || slot >= arenas.length || arenas[slot] == null
                    || t.generations()[slot] != HandleSlots.generation(handle)) {
                return; // stale, already freed, or never allocated -- idempotent
            }
            slots.release(slot);
            arena = arenas[slot];
            arenas[slot] = null;
            SEGMENT_ELEMENT.setRelease(t.segments(), slot, null);
        }
        // Closing a shared arena waits for in-flight accesses on other threads
        // to drain and then unmaps -- done outside the table lock so allocate()
        // on other threads is not stalled by it.
        arena.close();
    }

    /**
     * Raw segment behind {@code handle} (used by native downcalls and the SIMD lane bridge). Lock-free:
     * one volatile read of the table and one acquire read of its element. A segment freed right after
     * that has its arena closed, so the access throws {@link IllegalStateException}.
     */
    public MemorySegment segmentOf(long handle) {
        Table t = table;
        int slot = HandleSlots.slot(handle);
        if (slot >= 0 && slot < t.segments().length) {
            MemorySegment s = (MemorySegment) SEGMENT_ELEMENT.getAcquire(t.segments(), slot);
            if (s != null && t.generations()[slot] == HandleSlots.generation(handle)) {
                return s;
            }
        }
        // Covers freed, reused (stale generation), out-of-range, and post-close() handles.
        throw new IllegalStateException("Celeris: access through freed/stale/unknown handle 0x"
                + Long.toHexString(handle));
    }

    @Override
    public Object nativeSegment(long handle) {
        return segmentOf(handle);
    }

    @Override
    public boolean supportsRawAddress() {
        return true;
    }

    @Override
    public long rawAddress(long handle, long offset, long length) {
        MemorySegment segment = segmentOf(handle);
        // (offset | length) < 0 catches negatives; the subtraction form avoids overflow.
        if ((offset | length) < 0 || offset > segment.byteSize() - length) {
            throw new IndexOutOfBoundsException("Celeris: access [" + offset + ", " + (offset + length)
                    + ") outside allocation of " + segment.byteSize() + " bytes");
        }
        return segment.address() + offset;
    }

    // No byteBuffer() view: buffers over shared-arena segments are rejected by
    // JDK APIs that read their address (Deflater/Inflater throw "ByteBuffer
    // derived from closeable shared sessions not supported"), so callers take
    // their copy path instead.

    @Override
    public byte getByte(long handle, long offset) {
        return segmentOf(handle).get(ValueLayout.JAVA_BYTE, offset);
    }

    @Override
    public void setByte(long handle, long offset, byte value) {
        segmentOf(handle).set(ValueLayout.JAVA_BYTE, offset, value);
    }

    @Override
    public int getInt(long handle, long offset) {
        return segmentOf(handle).get(ValueLayout.JAVA_INT_UNALIGNED, offset);
    }

    @Override
    public void setInt(long handle, long offset, int value) {
        segmentOf(handle).set(ValueLayout.JAVA_INT_UNALIGNED, offset, value);
    }

    @Override
    public long getLong(long handle, long offset) {
        return segmentOf(handle).get(ValueLayout.JAVA_LONG_UNALIGNED, offset);
    }

    @Override
    public void setLong(long handle, long offset, long value) {
        segmentOf(handle).set(ValueLayout.JAVA_LONG_UNALIGNED, offset, value);
    }

    @Override
    public long getLongAcquire(long handle, long offset) {
        // JAVA_LONG_UNALIGNED has no built-in acquire/release variant on
        // MemorySegment directly, the aligned layout does. Slot state
        // words are always allocated at Long.BYTES-aligned offsets by
        // MpscRingBuffer, so the alignment requirement is already
        // satisfied in practice -- this uses the aligned, VarHandle-backed
        // access path specifically to get real acquire semantics.
        return (long) LONG_ACQUIRE_RELEASE_HANDLE.getAcquire(segmentOf(handle), offset);
    }

    @Override
    public void setLongRelease(long handle, long offset, long value) {
        LONG_ACQUIRE_RELEASE_HANDLE.setRelease(segmentOf(handle), offset, value);
    }

    @Override
    public int getIntAcquire(long handle, long offset) {
        return (int) INT_ACQUIRE_RELEASE_HANDLE.getAcquire(segmentOf(handle), offset);
    }

    @Override
    public void setIntRelease(long handle, long offset, int value) {
        INT_ACQUIRE_RELEASE_HANDLE.setRelease(segmentOf(handle), offset, value);
    }

    @Override
    public short getShort(long handle, long offset) {
        return segmentOf(handle).get(ValueLayout.JAVA_SHORT_UNALIGNED, offset);
    }

    @Override
    public void setShort(long handle, long offset, short value) {
        segmentOf(handle).set(ValueLayout.JAVA_SHORT_UNALIGNED, offset, value);
    }

    @Override
    public float getFloat(long handle, long offset) {
        return segmentOf(handle).get(ValueLayout.JAVA_FLOAT_UNALIGNED, offset);
    }

    @Override
    public void setFloat(long handle, long offset, float value) {
        segmentOf(handle).set(ValueLayout.JAVA_FLOAT_UNALIGNED, offset, value);
    }

    @Override
    public void fill(long handle, long offset, long length, byte value) {
        segmentOf(handle).asSlice(offset, length).fill(value);
    }

    @Override
    public void copyFromHeap(long handle, long dstOffset, byte[] src, int srcOffset, int length) {
        MemorySegment.copy(src, srcOffset, segmentOf(handle), ValueLayout.JAVA_BYTE, dstOffset, length);
    }

    @Override
    public void copyToHeap(long handle, long srcOffset, byte[] dst, int dstOffset, int length) {
        MemorySegment.copy(segmentOf(handle), ValueLayout.JAVA_BYTE, srcOffset, dst, dstOffset, length);
    }

    @Override
    public void copy(long srcHandle, long srcOffset, long dstHandle, long dstOffset, long length) {
        MemorySegment.copy(segmentOf(srcHandle), srcOffset, segmentOf(dstHandle), dstOffset, length);
    }

    @Override
    public String name() {
        return "FFM";
    }

    @Override
    public void close() {
        Arena[] toClose;
        synchronized (tableLock) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = arenas;
            arenas = new Arena[0];
            table = new Table(new MemorySegment[0], new int[0]);
        }
        for (Arena a : toClose) {
            if (a != null) {
                a.close();
            }
        }
    }
}
