package net.bichal.mods.celeris.graph.segmented;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopology;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.util.math.BranchlessTables;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The topology owns the position index. A junction has six branch slots,
 * while all interiors of a run share one slot.
 * Segments keep their index in the live list for constant-time removal.
 * Mutations are single-threaded (server thread), matching NetworkTopologyImpl.
 */
public final class SegmentedGraphImpl<T> implements SegmentedGraph<T> {

    private static final int DIRS = NetworkTopology.MAX_NEIGHBORS;

    private final NetworkTopology topology;
    @SuppressWarnings("unchecked")
    private GraphSegmentImpl<T>[][] slots = (GraphSegmentImpl<T>[][]) new GraphSegmentImpl[64][];
    private final ArrayList<GraphSegmentImpl<T>> allSegments = new ArrayList<>();
    private final Collection<GraphSegment<T>> segmentsView = Collections.unmodifiableList(allSegments);
    private final Supplier<T> emptyPayload;
    private final PayloadMigrator<T> migrator;
    private SegmentGraphListener<T> listener;
    private GraphSegmentImpl<T>[] dirtyQueue = newSegmentArray(16);
    private int dirtyCount;

    // Change tracking, active only when a migrator is set: segments dropped
    // and created by the mutation in progress, so the migrator sees the net
    // difference. A rebuilt segment of unchanged shape is relinked, not replaced.
    private final ArrayList<GraphSegmentImpl<T>> removedInCall = new ArrayList<>();
    private final ArrayList<GraphSegmentImpl<T>> createdInCall = new ArrayList<>();
    /** The removed ones by {@link #endsKey}, chained through {@code nextRemoved}. One that came back leaves a null in its list until the end. */
    private final Long2ObjectOpenHashMap<GraphSegmentImpl<T>> removedByEnds = new Long2ObjectOpenHashMap<>();
    private final List<GraphSegment<T>> removedView = Collections.unmodifiableList(removedInCall);
    private final List<GraphSegment<T>> createdView = Collections.unmodifiableList(createdInCall);
    private boolean migrating;
    private long nextSegmentId;
    private long structureVersion;

    // Trace scratch: a straight run can be arbitrarily long, so this grows
    // geometrically and is reused across traces (zero steady-state allocation).
    private long[] pathScratch = new long[32];

    public SegmentedGraphImpl(NetworkTopology topology, Supplier<T> emptyPayload) {
        this(topology, emptyPayload, null);
    }

    /**
     * @param migrator optional; carries payload state across splits and merges.
     *                 With it, segments rebuilt to an unchanged shape keep
     *                 their id and payload. See {@link PayloadMigrator}.
     */
    public SegmentedGraphImpl(NetworkTopology topology, Supplier<T> emptyPayload, PayloadMigrator<T> migrator) {
        this.topology = topology;
        this.emptyPayload = emptyPayload;
        this.migrator = migrator;
    }

    @SuppressWarnings("unchecked")
    private static <T> GraphSegmentImpl<T>[] newSegmentArray(int n) {
        return (GraphSegmentImpl<T>[]) new GraphSegmentImpl[n];
    }

    private boolean tracking() {
        return migrator != null || listener != null;
    }

    @Override
    public void setListener(SegmentGraphListener<T> listener) {
        beginMutation();
        this.listener = listener;
    }

    @Override
    public void markPayloadDirty(GraphSegment<T> segment) {
        GraphSegmentImpl<T> impl = (GraphSegmentImpl<T>) segment;
        if (impl.dirtyQueued || impl.listIndex < 0) {
            return;
        }
        impl.dirtyQueued = true;
        if (dirtyCount == dirtyQueue.length) {
            dirtyQueue = Arrays.copyOf(dirtyQueue, dirtyCount << 1);
        }
        dirtyQueue[dirtyCount++] = impl;
    }

    @Override
    public int flushDirty() {
        int reported = 0;
        // The listener may mark again while we drain; those wait for the next flush.
        int n = dirtyCount;
        GraphSegmentImpl<T>[] reportBatch = dirtyQueue;
        for (int i = 0; i < n; i++) {
            GraphSegmentImpl<T> s = reportBatch[i];
            s.dirtyQueued = false;
            if (s.listIndex >= 0 && listener != null) {
                reported++;
                listener.payloadDirty(s);
            }
        }
        // A listener that marked again may have grown (replaced) the queue: compact the current array.
        GraphSegmentImpl<T>[] batch = dirtyQueue;
        if (dirtyCount == n) {
            Arrays.fill(batch, 0, n, null);
            dirtyCount = 0;
        } else {
            System.arraycopy(batch, n, batch, 0, dirtyCount - n);
            Arrays.fill(batch, dirtyCount - n, dirtyCount, null);
            dirtyCount -= n;
        }
        return reported;
    }

    @Override
    public long structureVersion() {
        return structureVersion;
    }

    @Override
    public int segmentCount() {
        return allSegments.size();
    }

    @Override
    public GraphSegment<T> segmentByIndex(int index) {
        return allSegments.get(index);
    }

    @Override
    public GraphSegment<T> branchAt(NodeId id, int direction) {
        GraphSegmentImpl<T>[] byDir = branches(id);
        return byDir == null ? null : byDir[direction];
    }

    @Override
    public void forEachBranchAt(NodeId id, SegmentVisitor<T> visitor) {
        GraphSegmentImpl<T>[] byDir = branches(id);
        if (byDir == null) {
            return;
        }
        for (int d = 0; d < DIRS; d++) {
            if (byDir[d] != null) {
                visitor.visit(byDir[d], d);
            }
        }
    }

    @Override
    public void forEachNeighbor(GraphSegment<T> segment, SegmentVisitor<T> visitor) {
        visitNeighbors(segment.nodeA(), segment, visitor);
        visitNeighbors(segment.nodeB(), segment, visitor);
    }

    private void visitNeighbors(NodeId endpoint, GraphSegment<T> self, SegmentVisitor<T> visitor) {
        GraphSegmentImpl<T>[] byDir = branches(endpoint);
        if (byDir == null) {
            return;
        }
        for (int d = 0; d < DIRS; d++) {
            GraphSegmentImpl<T> other = byDir[d];
            if (other != null && other != self) {
                visitor.visit(other, d);
            }
        }
    }

    private void beginMutation() {
        if (migrating) {
            throw new IllegalStateException("The graph cannot be mutated from a PayloadMigrator");
        }
    }

    /** Hands the net change of the finished mutation to the migrator, then forgets it. */
    private void endMutation() {
        if (!tracking()) {
            return;
        }
        try {
            removedInCall.removeIf(Objects::isNull);
            createdInCall.removeIf(Objects::isNull);
            if (!removedInCall.isEmpty() || !createdInCall.isEmpty()) {
                structureVersion++;
                migrating = true;
                if (migrator != null) {
                    migrator.migrate(removedView, createdView);
                }
                if (listener != null) {
                    for (int i = 0, n = removedInCall.size(); i < n; i++) {
                        listener.segmentRemoved(removedInCall.get(i));
                    }
                    for (int i = 0, n = createdInCall.size(); i < n; i++) {
                        listener.segmentCreated(createdInCall.get(i));
                    }
                }
            }
        } finally {
            migrating = false;
            for (int i = 0, n = createdInCall.size(); i < n; i++) {
                GraphSegmentImpl<T> segment = createdInCall.get(i);
                if (segment != null) {
                    segment.createdAt = -1;
                }
            }
            createdInCall.clear();
            removedInCall.clear();
            removedByEnds.clear();
        }
    }

    @Override
    public void addNode(NodeId id, ConnectionMask connections) {
        beginMutation();
        try {
            setNode(id, connections);
        } finally {
            endMutation();
        }
    }

    /** Adds the node, or changes the connections of one that is there. */
    private void setNode(NodeId id, ConnectionMask connections) {
        if (changeNode(id, connections)) {
            traceThrough(id);
        }
    }

    private boolean changeNode(NodeId id, ConnectionMask connections) {
        int index = topology.denseIndexOf(id);
        if (index >= 0) {
            if (topology.connectionBitsAt(index) == connections.bits()) {
                return false;
            }
            removeSegmentsThrough(index);
        }
        topology.addNode(id, connections);
        return true;
    }

    @Override
    public void addNodes(long[] rawIds, int[] connectionBits, int count) {
        if (count < 0 || count > rawIds.length || count > connectionBits.length) {
            throw new IllegalArgumentException("count " + count + " exceeds the arrays");
        }
        beginMutation();
        try {
            addNodesInternal(rawIds, connectionBits, count);
        } finally {
            endMutation();
        }
    }

    private void addNodesInternal(long[] rawIds, int[] connectionBits, int count) {
        long[] changed = new long[count];
        int changes = 0;
        for (int i = 0; i < count; i++) {
            NodeId id = new NodeId(rawIds[i]);
            ConnectionMask connections = ConnectionMask.of(connectionBits[i]);
            if (changeNode(id, connections)) {
                changed[changes++] = rawIds[i];
            }
        }

        if (changes == 0) {
            return;
        }

        // Where the new runs start. A run is walked once however many of its nodes were added: positions already walked are not entered again.
        LongOpenHashSet affected = new LongOpenHashSet();
        BitSet walked = new BitSet();
        for (int i = 0; i < changes; i++) {
            long raw = changed[i];
            int index = topology.denseIndexOf(new NodeId(raw));
            if (walked.get(index)) {
                continue;
            }
            int bits = topology.connectionBitsAt(index); // the last ones, if it is there twice
            if (GraphNodeState.isJunction(bits)) {
                affected.add(raw);
            } else {
                walked.set(index);
                collectJunctions(raw, bits, walked, affected);
            }
        }

        long[] junctions = affected.toLongArray();
        Arrays.sort(junctions); // same result whatever the hash order
        for (long raw : junctions) {
            traceFrom(new NodeId(raw));
        }
    }

    /** Adds to {@code out} the junction at the end of each straight run leaving {@code fromRaw} through {@code bits}. */
    private void collectJunctions(long fromRaw, int bits, BitSet walked, LongOpenHashSet out) {
        for (int rem = bits; rem != 0; rem &= rem - 1) {
            long current = fromRaw;
            int travelDir = Integer.numberOfTrailingZeros(rem);
            while (true) {
                current = NodeId.stepRaw(current, travelDir);
                int index = topology.denseIndexOf(new NodeId(current));
                if (index < 0) {
                    break;
                }
                int currentBits = topology.connectionBitsAt(index);
                if (GraphNodeState.isJunction(currentBits)) {
                    out.add(current);
                    break;
                }
                int incoming = BranchlessTables.opposite(travelDir);
                if (!GraphNodeState.has(currentBits, incoming)) {
                    break; // its run passes by: this walk does not follow it, so it must not count as walked
                }
                if (walked.get(index)) {
                    break;
                }
                walked.set(index);
            }
        }
    }

    @Override
    public void removeNode(NodeId id) {
        beginMutation();
        try {
            removeNodeInternal(id);
        } finally {
            endMutation();
        }
    }

    private void removeNodeInternal(NodeId id) {
        int index = topology.denseIndexOf(id);
        if (index < 0) {
            return;
        }
        removeSegmentsThrough(index);
        topology.removeNode(id);
    }

    @Override
    public void updateConnections(NodeId id, ConnectionMask connections) {
        beginMutation();
        try {
            setNode(id, connections);
        } finally {
            endMutation();
        }
    }

    /**
     * Drops the segments that a node is on, before anything about it changes. No other can change with it: a run is
     * made of nothing but its own nodes.
     */
    private void removeSegmentsThrough(int index) {
        GraphSegmentImpl<T>[] found = at(index);
        if (found != null) {
            for (GraphSegmentImpl<T> segment : found) {
                if (segment != null) {
                    unregisterSegment(segment);
                }
            }
        }
    }

    private void traceThrough(NodeId id) {
        int index = topology.denseIndexOf(id);
        int bits = topology.connectionBitsAt(index);
        if (GraphNodeState.isJunction(bits)) {
            traceFrom(id);
            return;
        }
        int behind = Integer.numberOfTrailingZeros(bits);
        int current = index;
        while ((current = topology.neighborInDirection(current, behind)) >= 0 && current != index) {
            if (GraphNodeState.isJunction(topology.connectionBitsAt(current))) {
                traceSegment(topology.nodeIdAt(current), current, BranchlessTables.opposite(behind));
                return;
            }
        }
    }

    private void traceFrom(NodeId junction) {
        int index = topology.denseIndexOf(junction);
        for (int rem = topology.connectionBitsAt(index); rem != 0; rem &= rem - 1) {
            traceSegment(junction, index, Integer.numberOfTrailingZeros(rem));
        }
    }

    /** Live, unmodifiable view -- never copied. Do not mutate the graph while iterating it. */
    @Override
    public Collection<GraphSegment<T>> segments() {
        return segmentsView;
    }

    private GraphSegmentImpl<T>[] at(int index) {
        return index >= 0 && index < slots.length ? slots[index] : null;
    }

    private GraphSegmentImpl<T>[] branches(NodeId id) {
        GraphSegmentImpl<T>[] found = at(topology.denseIndexOf(id));
        return found != null && found.length == DIRS ? found : null;
    }

    @Override
    public GraphSegment<T> segmentAt(NodeId id) {
        GraphSegmentImpl<T>[] found = at(topology.denseIndexOf(id));
        if (found != null) {
            for (GraphSegmentImpl<T> segment : found) {
                if (segment != null) {
                    return segment;
                }
            }
        }
        return null;
    }

    @Override
    public Map<GraphSegment<T>, Integer> branchesAt(NodeId id) {
        GraphSegmentImpl<T>[] byDir = branches(id);
        if (byDir == null) {
            return Map.of();
        }
        Map<GraphSegment<T>, Integer> result = new HashMap<>(8);
        for (int d = 0; d < DIRS; d++) {
            if (byDir[d] != null) {
                result.put(byDir[d], d);
            }
        }
        return result;
    }

    @Override
    public Map<GraphSegment<T>, Integer> neighbors(GraphSegment<T> segment) {
        Map<GraphSegment<T>, Integer> result = new HashMap<>(12);
        forEachNeighbor(segment, result::put);
        return result;
    }

    private void unregisterSegment(GraphSegmentImpl<T> segment) {
        if (!tracking()) {
            structureVersion++;
        } else {
            if (segment.createdAt >= 0) {
                createdInCall.set(segment.createdAt, null);
                segment.createdAt = -1;
            } else {
                segment.removedAt = removedInCall.size();
                removedInCall.add(segment);
                segment.nextRemoved = removedByEnds.put(endsKey(segment.nodeA().raw(), segment.nodeB().raw()), segment);
            }
        }
        removeFromAll(segment);
        removeEndpointEntry(segment.nodeA(), segment);
        removeEndpointEntry(segment.nodeB(), segment);
        for (int i = 1, end = segment.positionCount() - 1; i < end; i++) {
            slots[topology.denseIndexOf(new NodeId(segment.rawPositionAt(i)))] = null;
        }
    }

    private void removeFromAll(GraphSegmentImpl<T> segment) {
        int idx = segment.listIndex;
        if (idx < 0) {
            return;
        }
        int lastIdx = allSegments.size() - 1;
        GraphSegmentImpl<T> last = allSegments.remove(lastIdx);
        if (last != segment) {
            allSegments.set(idx, last);
            last.listIndex = idx;
        }
        segment.listIndex = -1;
    }

    private void removeEndpointEntry(NodeId endpoint, GraphSegmentImpl<T> segment) {
        int index = topology.denseIndexOf(endpoint);
        GraphSegmentImpl<T>[] byDir = slots[index];
        if (byDir == null) {
            return;
        }
        boolean any = false;
        for (int d = 0; d < DIRS; d++) {
            if (byDir[d] == segment) {
                byDir[d] = null;
            } else if (byDir[d] != null) {
                any = true;
            }
        }
        if (!any) {
            slots[index] = null;
        }
    }

    private void traceSegment(NodeId start, int index, int direction) {
        GraphSegmentImpl<T>[] existing = at(index);
        if (existing != null && existing[direction] != null) {
            return;
        }
        long[] path = pathScratch;
        int count = 1;
        path[0] = start.raw();
        // Every non-junction is a straight pair. A reciprocal edge always continues in the same direction.
        while ((index = topology.neighborInDirection(index, direction)) >= 0) {
            if (count == path.length) {
                path = pathScratch = Arrays.copyOf(path, path.length << 1);
            }
            path[count] = NodeId.stepRaw(path[count - 1], direction);
            count++;
            if (GraphNodeState.isJunction(topology.connectionBitsAt(index))) {
                registerSegment(path, count, start, direction, new NodeId(path[count - 1]), BranchlessTables.opposite(direction));
                return;
            }
        }
    }

    private GraphSegmentImpl<T>[] endpointSlots(NodeId endpoint) {
        int index = topology.denseIndexOf(endpoint);
        if (slots[index] == null) {
            slots[index] = newSegmentArray(DIRS);
        }
        return slots[index];
    }

    /** The same for a run from either end; others may share it. */
    private static long endsKey(long a, long b) {
        return a * 0x9E3779B97F4A7C15L + b * 0x9E3779B97F4A7C15L ^ (a ^ b);
    }

    private void registerSegment(long[] path, int count, NodeId nodeA, int dirFromA, NodeId nodeB, int dirFromB) {
        if (tracking()) {
            long key = endsKey(nodeA.raw(), nodeB.raw());
            for (GraphSegmentImpl<T> before = null, old = removedByEnds.get(key); old != null; before = old, old = old.nextRemoved) {
                int match = old.compareRun(path, count);
                if (match == GraphSegmentImpl.RUN_DIFFERENT) {
                    continue;
                }
                if (before != null) {
                    before.nextRemoved = old.nextRemoved;
                } else if (old.nextRemoved != null) {
                    removedByEnds.put(key, old.nextRemoved);
                } else {
                    removedByEnds.remove(key);
                }
                old.nextRemoved = null;
                removedInCall.set(old.removedAt, null);
                if (match == GraphSegmentImpl.RUN_SAME) {
                    linkSegment(old, dirFromA, dirFromB);
                } else {
                    // Traced from the other end: keep the segment's original orientation.
                    linkSegment(old, dirFromB, dirFromA);
                }
                return;
            }
        }
        GraphSegmentImpl<T> segment = new GraphSegmentImpl<>(nextSegmentId++, path, count, nodeA, nodeB, emptyPayload.get());
        if (tracking()) {
            segment.createdAt = createdInCall.size();
            createdInCall.add(segment);
        }
        linkSegment(segment, dirFromA, dirFromB);
    }

    private void linkSegment(GraphSegmentImpl<T> segment, int dirAtA, int dirAtB) {
        if (!tracking()) {
            structureVersion++;
        }
        segment.listIndex = allSegments.size();
        allSegments.add(segment);
        if (slots.length < topology.denseCapacity()) {
            slots = Arrays.copyOf(slots, Math.max(slots.length * 2, topology.denseCapacity()));
        }
        endpointSlots(segment.nodeA())[dirAtA] = segment;
        endpointSlots(segment.nodeB())[dirAtB] = segment;
        if (segment.positionCount() > 2) {
            GraphSegmentImpl<T>[] inside = newSegmentArray(1);
            inside[0] = segment;
            int index = topology.denseIndexOf(segment.nodeA());
            for (int i = 1, end = segment.positionCount() - 1; i < end; i++) {
                index = topology.neighborInDirection(index, dirAtA);
                slots[index] = inside;
            }
        }
    }
}
