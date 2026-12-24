package net.bichal.mods.celeris.core.memory.backend;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;

/**
 * Compatibility path: backs every handle with a {@link ByteBuffer#allocateDirect}
 * buffer instead of a {@code MemorySegment}. Still off-heap (the JVM allocates
 * these outside the managed heap exactly like FFM segments) and still
 * zero-copy for bulk transfers via {@link ByteBuffer#put}/{@link ByteBuffer#get}
 * -- what's lost versus {@code FfmMemoryBackend} is the ability to hand a raw
 * pointer to native code (so native zstd is unavailable in this mode and
 * {@code CelerisCodecs} picks deflate instead; {@link #byteBuffer} still lets
 * deflate work on these buffers in place).
 *
 * <p>Byte order is pinned to {@link ByteOrder#LITTLE_ENDIAN} to match the
 * layout {@code FfmMemoryBackend} produces via {@code JAVA_INT_UNALIGNED}/
 * {@code JAVA_LONG_UNALIGNED} on every platform this mod targets (x86_64,
 * aarch64) -- so a wire format written by one backend reads correctly under
 * the other, which matters for {@code FrameHeader} and any persisted bytes.
 */
public final class HeapMemoryBackend implements MemoryBackend {

    // Real acquire/release semantics over a direct ByteBuffer -- unlike
    // plain getLong/putLong, this VarHandle gives the same happens-before
    // guarantee FfmMemoryBackend's aligned-layout VarHandle gives, which
    // MpscRingBuffer's cross-thread state-word protocol depends on for
    // correctness, not just performance.
    private static final VarHandle LONG_ACQUIRE_RELEASE_HANDLE =
            MethodHandles.byteBufferViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_ACQUIRE_RELEASE_HANDLE =
            MethodHandles.byteBufferViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle BUFFER_ELEMENT =
            MethodHandles.arrayElementVarHandle(Slot[].class);

    /** A live allocation. The generation makes a stale handle (freed, slot reused) fail instead of aliasing a newer one. */
    private record Slot(ByteBuffer buffer, int generation) {
    }

    // Same lock-free handle table design as FfmMemoryBackend: readers do one
    // volatile array read + one acquire element read; allocate/free serialize
    // on `tableLock` and publish grown tables whole.
    private volatile Slot[] buffers = new Slot[HandleSlots.INITIAL_CAPACITY];
    private int[] generations = new int[HandleSlots.INITIAL_CAPACITY];
    private final HandleSlots slots = new HandleSlots();
    private final Object tableLock = new Object();
    private boolean closed;

    @Override
    public long allocate(long byteSize, long alignment) {
        if (alignment <= 0 || Long.bitCount(alignment) != 1) {
            throw new IllegalArgumentException("alignment must be a power of two: " + alignment);
        }
        if (byteSize < 0 || byteSize > Integer.MAX_VALUE - 64 || alignment > Integer.MAX_VALUE - byteSize) {
            throw new IllegalArgumentException("HeapMemoryBackend cannot allocate " + byteSize
                    + " bytes aligned to " + alignment);
        }
        ByteBuffer buffer = alignedDirect((int) byteSize, (int) alignment);
        synchronized (tableLock) {
            if (closed) {
                throw new IllegalStateException("HeapMemoryBackend is closed");
            }
            int slot = slots.peek();
            Slot[] table = buffers;
            if (slot >= table.length) {
                int newLen = table.length << 1;
                int[] grown = Arrays.copyOf(generations, newLen);
                table = Arrays.copyOf(table, newLen);
                generations = grown;
                buffers = table;
            }
            int generation = HandleSlots.nextGeneration(generations[slot]);
            Slot allocated = new Slot(buffer, generation);
            slots.take();
            generations[slot] = generation;
            BUFFER_ELEMENT.setRelease(table, slot, allocated);
            return HandleSlots.handle(slot, generation);
        }
    }

    /** {@code ByteBuffer} has no alignment control: over-allocate, and slice from the first aligned address. */
    private static ByteBuffer alignedDirect(int size, int alignment) {
        // NOT alignedSlice(): that also rounds the *limit* down to the
        // alignment, silently shrinking the buffer below `size`. Compute the
        // aligned start ourselves and slice exactly `size` bytes from there.
        ByteBuffer raw = ByteBuffer.allocateDirect(size + alignment - 1);
        int misalignment = raw.alignmentOffset(0, alignment);
        int start = misalignment == 0 ? 0 : alignment - misalignment;
        return raw.slice(start, size).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Override
    public void free(long handle) {
        int slot = HandleSlots.slot(handle);
        synchronized (tableLock) {
            Slot[] table = buffers;
            if (slot < 0 || slot >= table.length || table[slot] == null
                    || table[slot].generation() != HandleSlots.generation(handle)) {
                return; // idempotent; a stale handle never frees a newer allocation
            }
            slots.release(slot);
            BUFFER_ELEMENT.setRelease(table, slot, null);
        }
        // Direct memory is released by the buffer's Cleaner once unreachable (after a GC):
        // dropping the table reference is the only step available to us here. Not eager.
    }

    /** Offsets and lengths beyond int range fail like the other backends do, instead of wrapping. */
    private static int idx(long value) {
        if (value != (int) value) {
            throw new IndexOutOfBoundsException("offset/length out of range: " + value);
        }
        return (int) value;
    }

    private ByteBuffer bufferOf(long handle) {
        Slot[] table = buffers;
        int index = HandleSlots.slot(handle);
        Slot slot = index >= 0 && index < table.length ? (Slot) BUFFER_ELEMENT.getAcquire(table, index) : null;
        if (slot == null || slot.generation() != HandleSlots.generation(handle)) {
            throw new IllegalStateException("Celeris: access through freed/unknown handle " + handle);
        }
        return slot.buffer();
    }

    @Override
    public byte getByte(long handle, long offset) {
        return bufferOf(handle).get(idx(offset));
    }

    @Override
    public void setByte(long handle, long offset, byte value) {
        bufferOf(handle).put(idx(offset), value);
    }

    @Override
    public int getInt(long handle, long offset) {
        return bufferOf(handle).getInt(idx(offset));
    }

    @Override
    public void setInt(long handle, long offset, int value) {
        bufferOf(handle).putInt(idx(offset), value);
    }

    @Override
    public long getLong(long handle, long offset) {
        return bufferOf(handle).getLong(idx(offset));
    }

    @Override
    public void setLong(long handle, long offset, long value) {
        bufferOf(handle).putLong(idx(offset), value);
    }

    @Override
    public long getLongAcquire(long handle, long offset) {
        return (long) LONG_ACQUIRE_RELEASE_HANDLE.getAcquire(bufferOf(handle), idx(offset));
    }

    @Override
    public void setLongRelease(long handle, long offset, long value) {
        LONG_ACQUIRE_RELEASE_HANDLE.setRelease(bufferOf(handle), idx(offset), value);
    }

    @Override
    public int getIntAcquire(long handle, long offset) {
        return (int) INT_ACQUIRE_RELEASE_HANDLE.getAcquire(bufferOf(handle), idx(offset));
    }

    @Override
    public void setIntRelease(long handle, long offset, int value) {
        INT_ACQUIRE_RELEASE_HANDLE.setRelease(bufferOf(handle), idx(offset), value);
    }

    @Override
    public short getShort(long handle, long offset) {
        return bufferOf(handle).getShort(idx(offset));
    }

    @Override
    public void setShort(long handle, long offset, short value) {
        bufferOf(handle).putShort(idx(offset), value);
    }

    @Override
    public float getFloat(long handle, long offset) {
        return bufferOf(handle).getFloat(idx(offset));
    }

    @Override
    public void setFloat(long handle, long offset, float value) {
        bufferOf(handle).putFloat(idx(offset), value);
    }

    @Override
    public void fill(long handle, long offset, long length, byte value) {
        ByteBuffer b = bufferOf(handle);
        int off = (int) Objects.checkFromIndexSize(offset, length, b.capacity()); // before the first byte is written
        int end = off + (int) length;
        // 8 bytes per store on the bulk of the range, byte tail.
        long word = (value & 0xFFL) * 0x0101010101010101L;
        int i = off;
        for (int wordEnd = end - 7; i < wordEnd; i += Long.BYTES) {
            b.putLong(i, word);
        }
        for (; i < end; i++) {
            b.put(i, value);
        }
    }

    // Absolute bulk transfers (Java 13+/16+) -- no duplicate()/position()
    // views allocated per call, and safe for concurrent callers on the same
    // buffer since no shared cursor state is touched.

    @Override
    public void copyFromHeap(long handle, long dstOffset, byte[] src, int srcOffset, int length) {
        bufferOf(handle).put(idx(dstOffset), src, srcOffset, length);
    }

    @Override
    public void copyToHeap(long handle, long srcOffset, byte[] dst, int dstOffset, int length) {
        bufferOf(handle).get(idx(srcOffset), dst, dstOffset, length);
    }

    @Override
    public void copy(long srcHandle, long srcOffset, long dstHandle, long dstOffset, long length) {
        bufferOf(dstHandle).put(idx(dstOffset), bufferOf(srcHandle), idx(srcOffset), idx(length));
    }

    @Override
    public ByteBuffer byteBuffer(long handle, long offset, int length) {
        return bufferOf(handle).slice(idx(offset), length).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Override
    public String name() {
        return "Heap (compat mode)";
    }

    @Override
    public void close() {
        synchronized (tableLock) {
            closed = true;
            buffers = new Slot[0];
        }
    }
}
