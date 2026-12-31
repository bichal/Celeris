package net.bichal.mods.celeris.client.gl;

import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import net.bichal.mods.celeris.util.math.BranchlessTables;

/**
 * Squares of a texture, each a power of two: a large one is split in four for smaller ones, and four free ones become
 * one again. No square ever overlaps another, or straddles the edge of a larger one.
 */
public final class SquarePool {

    private final int smallest, largest;
    /** Free squares by size: from {@link #smallest}, each twice the one before. In order, so that what is used stays together. */
    private final LongAVLTreeSet[] free;

    /** @param width a multiple of {@code largest}, as {@code height}; {@code smallest} and {@code largest} are powers of two */
    public SquarePool(int width, int height, int smallest, int largest) {
        if (!BranchlessTables.isPowerOfTwo(smallest) || !BranchlessTables.isPowerOfTwo(largest)
                || smallest > largest) {
            throw new IllegalArgumentException("Invalid square sizes " + smallest + " to " + largest);
        }
        this.smallest = smallest;
        this.largest = largest;
        this.free = new LongAVLTreeSet[index(largest) + 1];
        for (int i = 0; i < free.length; i++) {
            free[i] = new LongAVLTreeSet();
        }
        for (int y = 0; y + largest <= height; y += largest) {
            for (int x = 0; x + largest <= width; x += largest) {
                free[index(largest)].add(at(x, y));
            }
        }
    }

    private int index(int size) {
        if (size < smallest || size > largest || !BranchlessTables.isPowerOfTwo(size)) {
            throw new IllegalArgumentException("Invalid square size " + size);
        }
        return Integer.numberOfTrailingZeros(size) - Integer.numberOfTrailingZeros(smallest);
    }

    private static long at(int x, int y) {
        return (long) y << 32 | x;
    }

    public static int x(long square) {
        return (int) square;
    }

    public static int y(long square) {
        return (int) (square >>> 32);
    }

    /** A square of that size, or -1 when there is none. */
    public long take(int size) {
        int index = index(size), from = index;
        while (from < free.length && free[from].isEmpty()) {
            from++;
        }
        if (from == free.length) {
            return -1;
        }
        long square = free[from].firstLong();
        free[from].remove(square);
        for (; from > index; from--) {
            int half = smallest << from - 1, x = x(square), y = y(square);
            free[from - 1].add(at(x + half, y));
            free[from - 1].add(at(x, y + half));
            free[from - 1].add(at(x + half, y + half));
        }
        return square;
    }

    /** Gives one back that {@link #take} gave. */
    public void give(long square, int size) {
        int i = index(size);
        while (size < largest) {
            // Flipping one coordinate bit finds a sibling in the same parent.
            long row = (long) size << 32;
            LongAVLTreeSet level = free[i];
            if (!level.contains(square ^ size) || !level.contains(square ^ row) || !level.contains(square ^ row ^ size)) {
                break;
            }
            level.remove(square ^ size);
            level.remove(square ^ row);
            level.remove(square ^ row ^ size);
            square &= ~(row | size);
            size *= 2;
            i++;
        }
        free[i].add(square);
    }
}
