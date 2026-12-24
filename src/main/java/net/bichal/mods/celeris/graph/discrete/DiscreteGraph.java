package net.bichal.mods.celeris.graph.discrete;

import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NodeId;

/**
 * Public contract for the discrete/event-driven paradigm. Deliberately NOT
 * shaped like {@code SegmentedGraph} -- no {@code segments()}, no fusion
 * queries -- because every position is individually addressable and
 * individually meaningful here; collapsing would be the bug this whole
 * design avoids (see the architecture doc's diagnosis).
 */
public interface DiscreteGraph {

    void addNode(NodeId id, ConnectionMask connections, boolean isSource);

    void removeNode(NodeId id);

    void updateConnections(NodeId id, ConnectionMask connections);

    /**
     * External signal write -- e.g. a lever flipped, a block's own power changed: the node becomes a source that
     * holds {@code level} (0 to 15) whatever its neighbors have. Listeners hear of its own change at once, and of
     * what follows from it in the next pass.
     */
    void setSourceLevel(NodeId id, int level);

    /** Makes a source an ordinary node again, whose level the next pass takes from its neighbors. */
    void clearSource(NodeId id);

    /** Whether the node holds a level of its own, which may be 0. */
    boolean isSource(NodeId id);

    int signalLevelAt(NodeId id);

    /** Registers a listener fired once per changed node per propagate() pass, and by {@link #setSourceLevel}. */
    void addListener(DiscreteGraphListener listener);
}
