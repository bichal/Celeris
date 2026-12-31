package net.bichal.mods.celeris.graph.discrete;

import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;

import java.util.Arrays;

/**
 * Struct-of-arrays storage for discrete node state, indexed by the SAME
 * dense index {@code NetworkTopology} assigns ({@code denseIndexOf}) -- no
 * separate ID space, no translation table between "topology index" and
 * "discrete state index". One byte array, sized to NetworkTopology's current
 * dense size and grown geometrically on demand.
 *
 * <p>Field layout, one packed byte per node (fits the whole per-node state
 * in a single cache line read across 64 nodes):
 * <pre>
 *   bits [0..3] signal level      (0-15, matches vanilla attenuation range)
 *   bit  [4]    is source          (never decays, e.g. a lever/block)
 *   bits [5..7] reserved
 * </pre>
 */
public final class DiscreteNodeStore implements AutoCloseable {

    private static final int SIGNAL_MASK = 0x0F;
    private static final int SOURCE_BIT = 1 << 4;

    /** Null once it is closed. */
    private byte[] states;

    /** @param backend not used any more: reading an array takes less than a lookup in the backend */
    public DiscreteNodeStore(MemoryBackend backend, int initialCapacity) {
        this(initialCapacity);
    }

    public DiscreteNodeStore(int initialCapacity) {
        this.states = new byte[Math.max(initialCapacity, 1)];
    }

    private byte[] states() {
        byte[] all = states;
        if (all == null) {
            throw new IllegalStateException("Celeris node store is closed");
        }
        return all;
    }

    /** The raw packed state byte (0..255) -- one read for callers that need several fields. */
    public int packedState(int denseIndex) {
        return states()[denseIndex] & 0xFF;
    }

    public static int signalBits(int packed) {
        return packed & SIGNAL_MASK;
    }

    public static boolean isSourceBits(int packed) {
        return (packed & SOURCE_BIT) != 0;
    }

    public int signalLevel(int denseIndex) {
        return states()[denseIndex] & SIGNAL_MASK;
    }

    public void setSignalLevel(int denseIndex, int level) {
        byte current = states()[denseIndex];
        byte updated = (byte) ((current & ~SIGNAL_MASK) | (level & SIGNAL_MASK));
        states()[denseIndex] = updated;
    }

    public boolean isSource(int denseIndex) {
        return (states()[denseIndex] & SOURCE_BIT) != 0;
    }

    public void setSource(int denseIndex, boolean isSource) {
        byte current = states()[denseIndex];
        byte updated = isSource ? (byte) (current | SOURCE_BIT) : (byte) (current & ~SOURCE_BIT);
        states()[denseIndex] = updated;
    }

    /** Resets a slot to all-zero state -- called when a dense index is freed/reused by NetworkTopology. */
    public void clear(int denseIndex) {
        states()[denseIndex] = (byte) 0;
    }

    /** Grows the array, called by DiscreteGraphImpl when NetworkTopology's dense size outgrows capacity. */
    void ensureCapacity(int requiredCapacity) {
        if (requiredCapacity > states().length) {
            states = Arrays.copyOf(states, Integer.highestOneBit(requiredCapacity - 1) << 1);
        }
    }

    @Override
    public void close() {
        states = null;
    }
}
