package net.bichal.mods.celeris.core.memory.backend;

import java.util.Arrays;

/**
 * What the handle tables of the three backends share: which slot the next allocation takes, and the
 * handle that names it, {@code (generation << 32) | slot}. A slot's generation changes every time it
 * is taken, so the handle of a freed allocation never reaches a later one in the same slot.
 * Generations stay in {@code [1, 2^31)}: handles are always positive, and callers may use 0 and
 * negative values for "none".
 *
 * <p>Not thread-safe: a backend calls it under its table lock.
 */
final class HandleSlots {

    /** First length of a handle table; it doubles when it is full. */
    static final int INITIAL_CAPACITY = 64;

    private int[] free = new int[INITIAL_CAPACITY];
    private int freeCount;
    private int next;

    static int slot(long handle) {
        return (int) handle;
    }

    static int generation(long handle) {
        return (int) (handle >>> 32);
    }

    static long handle(int slot, int generation) {
        return ((long) generation << 32) | slot;
    }

    static int nextGeneration(int current) {
        return current == Integer.MAX_VALUE ? 1 : current + 1;
    }

    /** The slot of the next allocation. It stays free until {@link #take}, so whatever fails in between loses nothing. */
    int peek() {
        return freeCount > 0 ? free[freeCount - 1] : next;
    }

    /** Takes the slot {@link #peek} returned. */
    void take() {
        if (freeCount > 0) {
            freeCount--;
        } else {
            next++;
        }
    }

    void release(int slot) {
        if (freeCount == free.length) {
            free = Arrays.copyOf(free, free.length << 1);
        }
        free[freeCount++] = slot;
    }
}
