package net.bichal.mods.celeris.core.topology;

import net.bichal.mods.celeris.util.math.BranchlessTables;

/**
 * Opaque 64-bit identifier for a node in any Celeris network graph (segmented
 * or discrete). Wraps a packed world-space block position but the core
 * NEVER unpacks it for graph logic -- adjacency, hashing and equality all
 * operate on the raw long. Only {@link NodeIdCodec} (or a consumer's own
 * integration layer) ever needs to interpret the bits as X/Y/Z.
 *
 * <p>This is the one seam between Celeris's engine core and "a position in
 * some voxel world" -- deliberately a single opaque value type, not
 * {@code net.minecraft.core.BlockPos}, so nothing under core/, graph/ or
 * pipeline/ needs Minecraft on its classpath. A consumer mod's integration
 * layer is the only code that ever calls {@link NodeIdCodec#of}.
 *
 * <p>Bit layout (LSB first): {@code [x:26][z:26][y:12]}, signed
 * two's-complement per field, identical layout to vanilla BlockPos#asLong
 * so NodeIdCodec is a straight bit-copy with no arithmetic when the
 * consumer's positions already come from BlockPos.
 *
 * <p>Why a {@code record} over a raw {@code long} in every core signature:
 * for a single-{@code long} record the JIT reliably inlines/escape-analyzes
 * it away on hot paths (same reasoning the project already applies to
 * {@code GraphNodeState}, itself a record of a single {@code int}), and the
 * strong typing avoids confusing a NodeId with an unrelated {@code long}
 * handle (e.g. a {@code MemoryBackend} allocation handle) in a method
 * signature -- a class of bug the raw-long alternative cannot catch at
 * compile time.
 */
public record NodeId(long raw) {

    private static final int Y_BITS = 12;
    private static final int Z_BITS = 26;
    private static final int X_BITS = 26;

    private static final long Y_MASK = (1L << Y_BITS) - 1L;
    private static final long Z_MASK = (1L << Z_BITS) - 1L;
    private static final long X_MASK = (1L << X_BITS) - 1L;

    private static final int Y_SHIFT = 0;
    private static final int Z_SHIFT = Y_BITS;
    private static final int X_SHIFT = Y_BITS + Z_BITS;

    // By direction, as BranchlessTables orders them: what a step adds, and the bits of the coordinate it goes along.
    private static final long[] STEP = new long[6], STEP_FIELD = new long[6];

    static {
        for (int d = 0; d < 6; d++) {
            STEP[d] = (long) BranchlessTables.stepX(d) << X_SHIFT
                    | (long) BranchlessTables.stepZ(d) << Z_SHIFT
                    | (long) BranchlessTables.stepY(d) << Y_SHIFT;
            STEP_FIELD[d] = BranchlessTables.stepX(d) != 0 ? X_MASK << X_SHIFT
                    : BranchlessTables.stepZ(d) != 0 ? Z_MASK << Z_SHIFT : Y_MASK << Y_SHIFT;
        }
    }

    public static NodeId pack(int x, int y, int z) {
        return new NodeId(packRaw(x, y, z));
    }

    /** Smallest/largest x and z that survive packing (26-bit signed; vanilla's world border is about 30M). */
    public static final int MIN_XZ = -(1 << (X_BITS - 1));
    public static final int MAX_XZ = (1 << (X_BITS - 1)) - 1;

    /** Smallest/largest y that survives packing (12-bit signed; datapack dimensions stay within -2032..2031). */
    public static final int MIN_Y = -(1 << (Y_BITS - 1));
    public static final int MAX_Y = (1 << (Y_BITS - 1)) - 1;

    /** True when the coordinates fit the packed layout, i.e. {@link #pack} round-trips them. */
    public static boolean inRange(int x, int y, int z) {
        return x >= MIN_XZ && x <= MAX_XZ
                && z >= MIN_XZ && z <= MAX_XZ
                && y >= MIN_Y && y <= MAX_Y;
    }

    /** Like {@link #pack}, but throws instead of silently aliasing another position. */
    public static NodeId packChecked(int x, int y, int z) {
        if (!inRange(x, y, z)) {
            throw new IllegalArgumentException("Position out of NodeId range: " + x + ", " + y + ", " + z);
        }
        return new NodeId(packRaw(x, y, z));
    }

    /**
     * Packed-long form of {@link #pack} for allocation-free internals. Out-of-range
     * coordinates wrap silently and alias another position; use {@link #inRange}
     * or {@link #packChecked} for untrusted input.
     */
    public static long packRaw(int x, int y, int z) {
        return ((long) x & X_MASK) << X_SHIFT
                | ((long) z & Z_MASK) << Z_SHIFT
                | ((long) y & Y_MASK) << Y_SHIFT;
    }

    public static int xOf(long raw) {
        return (int) (raw << (64 - X_SHIFT - X_BITS) >> (64 - X_BITS));
    }

    public static int yOf(long raw) {
        return (int) (raw << (64 - Y_SHIFT - Y_BITS) >> (64 - Y_BITS));
    }

    public static int zOf(long raw) {
        return (int) (raw << (64 - Z_SHIFT - Z_BITS) >> (64 - Z_BITS));
    }

    /** Packed-long form of {@link #step}: no record instance created. */
    public static long stepRaw(long raw, int directionIndex) {
        // Within the bits of its own coordinate, so that one that is at its end wraps and leaves the others alone.
        long field = STEP_FIELD[directionIndex];
        return (raw + STEP[directionIndex]) & field | raw & ~field;
    }

    /** The direction that the position next to {@code fromRaw} is in, or -1 if {@code toRaw} is not next to it. */
    public static int directionTo(long fromRaw, long toRaw) {
        for (int d = 0; d < STEP.length; d++) {
            if (stepRaw(fromRaw, d) == toRaw) {
                return d;
            }
        }
        return -1;
    }

    public int x() {
        return xOf(raw);
    }

    public int y() {
        return yOf(raw);
    }

    public int z() {
        return zOf(raw);
    }

    /** Steps this id by one block in {@code directionIndex} (BranchlessTables ordinal order). */
    public NodeId step(int directionIndex) {
        return new NodeId(stepRaw(raw, directionIndex));
    }
}
