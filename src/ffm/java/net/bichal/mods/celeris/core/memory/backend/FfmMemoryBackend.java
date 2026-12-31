package net.bichal.mods.celeris.core.memory.backend;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Fast path: backs every handle with a real {@link MemorySegment}, each in
 * its own shared {@link Arena} so {@link #free} can reclaim it on its own.
 * Closing such an arena stops every thread of the JVM for a moment, so the last
 * few blocks that were freed are kept and given out again instead.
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

    // Handle table (see HandleSlots). Each handle owns a Block with its own
    // shared Arena (parallel `blocks` array). Any late access through a freed
    // handle fails fast with IllegalStateException: the generation has changed.
    // One that had already resolved its segment reads memory that is still
    // mapped, or fails too where the arena has been closed.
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
    private Block[] blocks = new Block[HandleSlots.INITIAL_CAPACITY];
    private final HandleSlots slots = new HandleSlots();
    private final Object tableLock = new Object();
    private boolean closed;

    /** Memory, and the arena that it is alone in. */
    private record Block(Arena arena, MemorySegment memory) {
    }

    /** The most blocks that are kept for the next allocations, and the most bytes in all of them. */
    private static final int MAX_SPARE_BLOCKS = 16;
    private static final long MAX_SPARE_BYTES = 8L << 20;
    private static final Block[] NOTHING = {};

    /** Blocks that were freed, the last one at the end. Guarded by {@link #tableLock}, as what follows. */
    private final Block[] spare = new Block[MAX_SPARE_BLOCKS];
    private int spareCount;
    private long spareBytes;

    @Override
    public long allocate(long byteSize, long alignment) {
        if (byteSize < 0 || alignment <= 0 || Long.bitCount(alignment) != 1) {
            throw new IllegalArgumentException("Celeris: cannot allocate " + byteSize + " bytes aligned to " + alignment);
        }
        Block block = takeSpare(byteSize, alignment);
        if (block == null) {
            Arena arena = Arena.ofShared();
            try {
                block = new Block(arena, arena.allocate(byteSize, alignment));
            } catch (Throwable t) {
                arena.close(); // out of memory
                throw t;
            }
        }
        try {
            MemorySegment segment = block.memory();
            if (segment.byteSize() != byteSize) {
                segment = segment.asSlice(0L, byteSize);
            }
            return register(block, segment);
        } catch (Throwable t) {
            block.arena().close(); // the backend is closed
            throw t;
        }
    }

    /** A kept block that is large enough, but not twice as large as it need be, with zeros in the part asked for; or null. */
    private Block takeSpare(long byteSize, long alignment) {
        Block found = null;
        synchronized (tableLock) {
            for (int i = spareCount - 1; i >= 0; i--) {
                MemorySegment memory = spare[i].memory();
                long size = memory.byteSize();
                if (size >= byteSize && size >> 1 <= byteSize && (memory.address() & (alignment - 1)) == 0L) {
                    found = spare[i];
                    System.arraycopy(spare, i + 1, spare, i, --spareCount - i);
                    spare[spareCount] = null;
                    spareBytes -= size;
                    break;
                }
            }
        }
        if (found != null) {
            found.memory().asSlice(0L, byteSize).fill((byte) 0);
        }
        return found;
    }

    private long register(Block block, MemorySegment segment) {
        synchronized (tableLock) {
            if (closed) {
                throw new IllegalStateException("FfmMemoryBackend is closed");
            }
            int slot = slots.peek();
            Table t = table;
            if (slot >= t.segments().length) {
                int newLen = t.segments().length << 1;
                Table grown = new Table(Arrays.copyOf(t.segments(), newLen), Arrays.copyOf(t.generations(), newLen));
                blocks = Arrays.copyOf(blocks, newLen);
                table = t = grown; // volatile publish of the whole table
            }
            slots.take();
            int generation = HandleSlots.nextGeneration(t.generations()[slot]);
            blocks[slot] = block;
            t.generations()[slot] = generation;
            // Release store orders the generation write before the segment becomes visible.
            SEGMENT_ELEMENT.setRelease(t.segments(), slot, segment);
            return HandleSlots.handle(slot, generation);
        }
    }

    @Override
    public void free(long handle) {
        int slot = HandleSlots.slot(handle);
        Block[] toClose;
        synchronized (tableLock) {
            Table t = table;
            if (slot < 0 || slot >= blocks.length || blocks[slot] == null
                    || t.generations()[slot] != HandleSlots.generation(handle)) {
                return; // stale, already freed, or never allocated -- idempotent
            }
            slots.release(slot);
            Block block = blocks[slot];
            blocks[slot] = null;
            SEGMENT_ELEMENT.setRelease(t.segments(), slot, null);
            toClose = keep(block);
        }
        // Closing a shared arena waits for in-flight accesses on other threads
        // to drain and then unmaps -- done outside the table lock so allocate()
        // on other threads is not stalled by it.
        closeAll(toClose);
    }

    /** Keeps the block for later, and returns those that there is no room for any more: the oldest ones, or itself if it is large. */
    private Block[] keep(Block block) {
        long size = block.memory().byteSize();
        if (size > MAX_SPARE_BYTES / 2) {
            return new Block[] {block};
        }
        int out = 0;
        long bytes = spareBytes + size;
        while (spareCount - out == MAX_SPARE_BLOCKS || bytes > MAX_SPARE_BYTES) {
            bytes -= spare[out++].memory().byteSize();
        }
        Block[] oldest = out == 0 ? NOTHING : Arrays.copyOf(spare, out);
        System.arraycopy(spare, out, spare, 0, spareCount - out);
        Arrays.fill(spare, spareCount - out, spareCount, null);
        spareCount -= out;
        spare[spareCount++] = block;
        spareBytes = bytes;
        return oldest;
    }

    /**
     * Raw segment behind {@code handle} (used by native downcalls and the SIMD lane bridge). Lock-free:
     * one volatile read of the table and one acquire read of its element. A segment freed right after
     * that stays mapped, or has its arena closed, and then the access throws {@link IllegalStateException}.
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
    public ByteBuffer copyView(long handle, long offset, int length) {
        return segmentOf(handle).asSlice(offset, length).asByteBuffer();
    }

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
        Block[] toClose, kept;
        synchronized (tableLock) {
            if (closed) {
                return;
            }
            closed = true;
            toClose = blocks;
            blocks = new Block[0];
            kept = Arrays.copyOf(spare, spareCount);
            Arrays.fill(spare, null);
            spareCount = 0;
            spareBytes = 0L;
            table = new Table(new MemorySegment[0], new int[0]);
        }
        closeAll(toClose);
        closeAll(kept);
    }

    private static void closeAll(Block[] blocks) {
        for (Block block : blocks) {
            if (block != null) {
                block.arena().close();
            }
        }
    }
}
