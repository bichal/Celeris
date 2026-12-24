package net.bichal.mods.celeris.util.math;

/**
 * Direction lookup tables and power-of-two arithmetic shared across the engine, for
 * per-block / per-tick loops.
 *
 * <p>Direction indices follow vanilla's {@code Direction} ordinal order:
 * {@code 0=DOWN, 1=UP, 2=NORTH, 3=SOUTH, 4=WEST, 5=EAST}.
 */
public final class BranchlessTables {

    private static final int[] OPPOSITE_DIRECTION = {1, 0, 3, 2, 5, 4};
    private static final int[] DIRECTION_STEP_X = {0, 0, 0, 0, -1, 1};
    private static final int[] DIRECTION_STEP_Y = {-1, 1, 0, 0, 0, 0};
    private static final int[] DIRECTION_STEP_Z = {0, 0, -1, 1, 0, 0};

    private BranchlessTables() {
    }

    public static int opposite(int directionIndex) {
        return OPPOSITE_DIRECTION[directionIndex];
    }

    public static int stepX(int directionIndex) {
        return DIRECTION_STEP_X[directionIndex];
    }

    public static int stepY(int directionIndex) {
        return DIRECTION_STEP_Y[directionIndex];
    }

    public static int stepZ(int directionIndex) {
        return DIRECTION_STEP_Z[directionIndex];
    }

    /** True if {@code value} is a power of two, which no negative value is. */
    public static boolean isPowerOfTwo(int value) {
        return value > 0 && (value & (value - 1)) == 0;
    }

    /** Rounds {@code value} up to the next multiple of a power-of-two {@code alignment}. */
    public static int alignUp(int value, int alignment) {
        int mask = alignment - 1;
        return (value + mask) & ~mask;
    }

    /** Rounds {@code value} up to the next multiple of a power-of-two {@code alignment} (64-bit). */
    public static long alignUp(long value, long alignment) {
        long mask = alignment - 1L;
        return (value + mask) & ~mask;
    }
}
