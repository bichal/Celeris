package net.bichal.mods.celeris.core.topology;

/**
 * Pure physical connectivity: which NodeIds are adjacent to which, and what
 * each node's ConnectionMask is. Knows nothing about segments, payloads,
 * signal levels, or fusion -- that is exactly the boundary that lets both
 * graph/segmented (which fuses straight runs on top of this) and
 * graph/discrete (which evaluates every node individually on top of this)
 * share one adjacency structure instead of each maintaining their own.
 *
 * <p>Mutations (addNode/removeNode/updateConnections) describe physical
 * topology changes only; segment fusion and per-node evaluation are layered
 * on top by the graph implementations.
 */
public interface NetworkTopology {

    void addNode(NodeId id, ConnectionMask connections);

    void removeNode(NodeId id);

    void updateConnections(NodeId id, ConnectionMask connections);

    /** {@code -1} if id is not a registered node. */
    int denseIndexOf(NodeId id);

    /** The NodeId currently occupying a dense index, or {@code null} if the index is not live. */
    NodeId nodeIdAt(int denseIndex);

    /** {@link ConnectionMask#NONE} if id is not a registered node. */
    ConnectionMask connectionsOf(NodeId id);

    /**
     * Writes the dense indices of the node's neighbors into {@code out}, which has room for {@link #MAX_NEIGHBORS}, and
     * returns how many there are. A node next to it is a neighbor if both have a connection towards the
     * other: one that only one of them has (the far side lost its own, and nobody has looked at this one yet) is no
     * link. Allocates nothing.
     */
    int neighborDenseIndices(int denseIndex, int[] out);

    /** Connection bits at a live index, or zero for a missing node. */
    default int connectionBitsAt(int index) {
        NodeId id = nodeIdAt(index);
        return id == null ? 0 : connectionsOf(id).bits();
    }

    /** Reciprocal neighbor in one direction, or -1. */
    default int neighborInDirection(int index, int direction) {
        NodeId id = nodeIdAt(index);
        if (id == null || !connectionsOf(id).has(direction)) {
            return -1;
        }
        NodeId other = id.step(direction);
        return connectionsOf(other).has(direction ^ 1) ? denseIndexOf(other) : -1;
    }

    /** Upper bound on neighbors per node (six cardinal directions). */
    int MAX_NEIGHBORS = 6;

    int nodeCount();

    /**
     * One past the highest dense index ever handed out (the size a
     * parallel per-dense-index array must have). Default is a conservative
     * {@link #nodeCount()} for topologies that never reuse/free indices.
     */
    default int denseCapacity() {
        return nodeCount();
    }
}
