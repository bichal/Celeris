package net.bichal.mods.celeris.util;

import sun.misc.Unsafe;

import java.lang.reflect.Field;

/**
 * Aligned, zeroed off-heap blocks on {@code sun.misc.Unsafe}, for the Unsafe memory backend and the
 * JNI physics engine. {@code jdk.unsupported} is resolved by default, so this needs no launch flag.
 * Accesses through {@link #UNSAFE} are unchecked: every caller checks its bounds first. Not API.
 */
@SuppressWarnings("removal")
public final class RawMemory {

    public static final Unsafe UNSAFE = load();
    public static final long BYTE_ARRAY_BASE = Unsafe.ARRAY_BYTE_BASE_OFFSET;

    /** The block as allocated, which is what {@link #free} takes. */
    public final long raw;
    /** The aligned address inside it. */
    public final long address;
    public final long size;

    private RawMemory(long size, long alignment) {
        long padding = alignment - 1;
        raw = UNSAFE.allocateMemory(Math.max(1, size + padding));
        address = (raw + padding) & -alignment;
        this.size = size;
        try {
            UNSAFE.setMemory(address, size, (byte) 0);
        } catch (RuntimeException | Error failure) {
            free();
            throw failure;
        }
    }

    private static Unsafe load() {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Allocates {@code size} zeroed bytes at a multiple of {@code alignment} (a power of two).
     *
     * @throws IllegalArgumentException if either is out of range
     * @throws OutOfMemoryError if there is no such block
     */
    public static RawMemory allocate(long size, long alignment) {
        if (size < 0 || alignment <= 0 || Long.bitCount(alignment) != 1 || size > Long.MAX_VALUE - alignment) {
            throw new IllegalArgumentException("Invalid allocation: size=" + size + ", alignment=" + alignment);
        }
        return new RawMemory(size, alignment);
    }

    private boolean freed;

    public synchronized void free() {
        if (!freed) {
            freed = true;
            UNSAFE.freeMemory(raw);
        }
    }

    /** Round-trips one value, so a JVM that forbids Unsafe memory access fails here and not mid-tick. */
    public static void probe() {
        RawMemory m = allocate(Long.BYTES, Long.BYTES);
        try {
            UNSAFE.putLong(m.address, 0x5EEDL);
            if (UNSAFE.getLong(m.address) != 0x5EEDL) {
                throw new IllegalStateException("Unsafe round-trip mismatch");
            }
        } finally {
            m.free();
        }
    }
}
