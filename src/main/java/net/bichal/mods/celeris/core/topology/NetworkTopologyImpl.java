package net.bichal.mods.celeris.core.topology;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.bichal.mods.celeris.util.math.BranchlessTables;

import java.util.Arrays;

/**
 * Default NetworkTopology: dense-indexed adjacency over primitive arrays.
 *
 * <p>Dense-index assignment is append-only with free-list reuse (never
 * shrinks the backing arrays on removeNode -- a freed index is pushed onto
 * {@code freeIndices} and reused by the next addNode), so denseIndexOf
 * results stay stable across unrelated mutations elsewhere in the graph.
 * This matters because {@code DiscreteNodeStore} (graph/discrete) indexes
 * its own parallel SoA arrays by this same dense index -- a reassignment
 * would silently corrupt unrelated node state.
 *
 * <p>The neighbors of each node, by direction, are kept too: a change of a node
 * looks its six neighbors up once and brings both ends up to date, and those who
 * walk the network, which happens far more often, look nothing up.
 */
public final class NetworkTopologyImpl implements NetworkTopology {

    private final Long2IntOpenHashMap denseIndexById = new Long2IntOpenHashMap();
    private long[] idByDenseIndex = new long[64];
    private byte[] connectionMaskByDenseIndex = new byte[64];
    /** Six for each node, by direction: the dense index of the neighbor that it is joined to there, plus one; or 0. */
    private int[] neighbors = new int[64 * NetworkTopology.MAX_NEIGHBORS];

    private final IntArrayList freeIndices = new IntArrayList();
    private int nextFreshIndex;

    public NetworkTopologyImpl() {
        denseIndexById.defaultReturnValue(-1);
    }

    @Override
    public void addNode(NodeId id, ConnectionMask connections) {
        int existing = denseIndexById.get(id.raw());
        if (existing >= 0) {
            if (connectionMaskByDenseIndex[existing] != connections.bits()) {
                connectionMaskByDenseIndex[existing] = (byte) connections.bits();
                join(existing);
            }
            return;
        }
        int idx = allocateIndex();
        denseIndexById.put(id.raw(), idx);
        idByDenseIndex[idx] = id.raw();
        connectionMaskByDenseIndex[idx] = (byte) connections.bits();
        join(idx);
    }

    @Override
    public void removeNode(NodeId id) {
        int idx = denseIndexById.remove(id.raw());
        if (idx < 0) {
            return;
        }
        connectionMaskByDenseIndex[idx] = 0;
        join(idx);
        idByDenseIndex[idx] = 0L;
        connectionMaskByDenseIndex[idx] = -1;
        freeIndices.add(idx);
    }

    @Override
    public void updateConnections(NodeId id, ConnectionMask connections) {
        addNode(id, connections);
    }

    /** Joins the node to those next to it, where both want to, and parts it from the others. */
    private void join(int idx) {
        long origin = idByDenseIndex[idx];
        int mask = connectionMaskByDenseIndex[idx];
        for (int dir = 0; dir < NetworkTopology.MAX_NEIGHBORS; dir++) {
            int at = idx * NetworkTopology.MAX_NEIGHBORS + dir, back = BranchlessTables.opposite(dir);
            boolean wanted = (mask & 1 << dir) != 0;
            if (!wanted && neighbors[at] == 0) {
                continue;
            }
            int other = wanted ? denseIndexById.get(NodeId.stepRaw(origin, dir)) : neighbors[at] - 1;
            boolean joined = wanted && other >= 0 && (connectionMaskByDenseIndex[other] & 1 << back) != 0;
            neighbors[at] = joined ? other + 1 : 0;
            if (other >= 0) {
                neighbors[other * NetworkTopology.MAX_NEIGHBORS + back] = joined ? idx + 1 : 0;
            }
        }
    }

    @Override
    public int denseIndexOf(NodeId id) {
        return denseIndexById.get(id.raw());
    }

    @Override
    public NodeId nodeIdAt(int denseIndex) {
        if (denseIndex < 0 || denseIndex >= nextFreshIndex || connectionMaskByDenseIndex[denseIndex] < 0) {
            return null;
        }
        return new NodeId(idByDenseIndex[denseIndex]);
    }

    @Override
    public ConnectionMask connectionsOf(NodeId id) {
        int idx = denseIndexById.get(id.raw());
        if (idx < 0) {
            return ConnectionMask.NONE;
        }
        return ConnectionMask.of(connectionMaskByDenseIndex[idx]);
    }

    @Override
    public int connectionBitsAt(int index) {
        return index < 0 || index >= nextFreshIndex ? 0 : Math.max(0, connectionMaskByDenseIndex[index]);
    }

    @Override
    public int neighborInDirection(int index, int direction) {
        return index < 0 || index >= nextFreshIndex ? -1 : neighbors[index * MAX_NEIGHBORS + direction] - 1;
    }

    @Override
    public int neighborDenseIndices(int denseIndex, int[] out) {
        if (denseIndex < 0 || denseIndex >= nextFreshIndex) {
            return 0;
        }
        int n = 0;
        for (int at = denseIndex * NetworkTopology.MAX_NEIGHBORS, end = at + NetworkTopology.MAX_NEIGHBORS; at < end; at++) {
            int neighbor = neighbors[at];
            if (neighbor != 0) {
                out[n++] = neighbor - 1;
            }
        }
        return n;
    }

    @Override
    public int nodeCount() {
        return denseIndexById.size();
    }

    @Override
    public int denseCapacity() {
        return nextFreshIndex;
    }

    private int allocateIndex() {
        if (!freeIndices.isEmpty()) {
            return freeIndices.removeInt(freeIndices.size() - 1);
        }
        int idx = nextFreshIndex++;
        ensureCapacity(idx + 1);
        return idx;
    }

    private void ensureCapacity(int required) {
        if (required <= idByDenseIndex.length) {
            return;
        }
        int newCapacity = Integer.highestOneBit(required - 1) << 1;
        idByDenseIndex = Arrays.copyOf(idByDenseIndex, newCapacity);
        connectionMaskByDenseIndex = Arrays.copyOf(connectionMaskByDenseIndex, newCapacity);
        neighbors = Arrays.copyOf(neighbors, Math.multiplyExact(newCapacity, NetworkTopology.MAX_NEIGHBORS));
    }
}
