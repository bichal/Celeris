package net.bichal.mods.celeris.graph.segmented;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopology;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.util.math.BranchlessTables;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Default {@link SegmentedGraph}: fuses straight runs of nodes into segments
 * (segmentByInteriorPos, segmentsByEndpointDir, rebuildAround,
 * findNearestJunction) on top of an injected {@link NetworkTopology}, which
 * owns the raw adjacency (which NodeId connects to which).
 *
 * <h2>Storage</h2>
 * <ul>
 *   <li>Keys are packed {@code NodeId.raw()} longs in fastutil maps -- no
 *       record hashing, no boxed {@code Integer} direction keys.</li>
 *   <li>Endpoint -> segment is a fixed {@code GraphSegmentImpl[6]} per
 *       endpoint (index = direction), replacing a {@code Map<Integer, _>}.</li>
 *   <li>{@link #segments()} is a live unmodifiable view over an
 *       {@code ArrayList}; segments store their index for O(1) swap-remove.
 *       No per-call copy (the pipeline calls this every tick).</li>
 * </ul>
 * Mutations are single-threaded (server thread), matching NetworkTopologyImpl.
 */
public final class SegmentedGraphImpl<T> implements SegmentedGraph<T> {

    private static final int DIRS = NetworkTopology.MAX_NEIGHBORS;

    private final NetworkTopology topology;
    private final Long2ObjectOpenHashMap<GraphSegmentImpl<T>[]> segmentsByEndpointDir = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<GraphSegmentImpl<T>> segmentByInteriorPos = new Long2ObjectOpenHashMap<>();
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
            dirtyQueue = java.util.Arrays.copyOf(dirtyQueue, dirtyCount << 1);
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
            java.util.Arrays.fill(batch, 0, n, null);
            dirtyCount = 0;
        } else {
            System.arraycopy(batch, n, batch, 0, dirtyCount - n);
            java.util.Arrays.fill(batch, dirtyCount - n, dirtyCount, null);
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
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(id.raw());
        return byDir == null ? null : byDir[direction];
    }

    @Override
    public void forEachBranchAt(NodeId id, SegmentVisitor<T> visitor) {
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(id.raw());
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
        visitNeighbors(segment.nodeA().raw(), segment, visitor);
        visitNeighbors(segment.nodeB().raw(), segment, visitor);
    }

    private void visitNeighbors(long endpointRaw, GraphSegment<T> self, SegmentVisitor<T> visitor) {
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(endpointRaw);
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
        if (isAlready(id, connections)) {
            return;
        }
        removeSegmentsThrough(id.raw());
        topology.addNode(id, connections);
        traceThrough(id);
    }

    /** Block updates come often, and mostly say what is so already: the segments, and what is in them, stay. */
    private boolean isAlready(NodeId id, ConnectionMask connections) {
        return topology.denseIndexOf(id) >= 0 && topology.connectionsOf(id).equals(connections);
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
            if (!isAlready(id, connections)) {
                removeSegmentsThrough(rawIds[i]);
                topology.addNode(id, connections);
                changed[changes++] = rawIds[i];
            }
        }

        // Where the new runs start. A run is walked once however many of its nodes were added: positions already walked are not entered again.
        LongOpenHashSet affected = new LongOpenHashSet();
        LongOpenHashSet walked = new LongOpenHashSet();
        for (int i = 0; i < changes; i++) {
            long raw = changed[i];
            int bits = topology.connectionsOf(new NodeId(raw)).bits(); // the last ones, if it is there twice
            if (GraphNodeState.isJunction(bits)) {
                affected.add(raw);
            } else {
                walked.add(raw);
                collectJunctions(raw, bits, walked, affected);
            }
        }

        long[] junctions = affected.toLongArray();
        java.util.Arrays.sort(junctions); // same result whatever the hash order
        for (long raw : junctions) {
            traceFrom(new NodeId(raw));
        }
    }

    /** Adds to {@code out} the junction at the end of each straight run leaving {@code fromRaw} through {@code bits}. */
    private void collectJunctions(long fromRaw, int bits, LongOpenHashSet walked, LongOpenHashSet out) {
        for (int rem = bits; rem != 0; rem &= rem - 1) {
            long current = fromRaw;
            int travelDir = Integer.numberOfTrailingZeros(rem);
            while (true) {
                current = NodeId.stepRaw(current, travelDir);
                NodeId currentId = new NodeId(current);
                if (topology.denseIndexOf(currentId) < 0) {
                    break;
                }
                int currentBits = topology.connectionsOf(currentId).bits();
                if (GraphNodeState.isJunction(currentBits)) {
                    out.add(current);
                    break;
                }
                int incoming = BranchlessTables.opposite(travelDir);
                if (!GraphNodeState.has(currentBits, incoming)) {
                    break; // its run passes by: this walk does not follow it, so it must not count as walked
                }
                if (!walked.add(current)) {
                    break; // an earlier walk already covered the rest of this run, in both directions
                }
                int outgoing = GraphNodeState.outgoingOtherThan(currentBits, incoming);
                if (outgoing == -1) {
                    break;
                }
                travelDir = outgoing;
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
        if (topology.denseIndexOf(id) < 0) {
            return;
        }
        removeSegmentsThrough(id.raw());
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
    private void removeSegmentsThrough(long idRaw) {
        GraphSegmentImpl<T> inside = segmentByInteriorPos.get(idRaw);
        if (inside != null) {
            unregisterSegment(inside);
        }
        removeSegmentsTouching(idRaw);
    }

    /** Makes the segments that a node is on, now that it is as it will be: those it ends, or the one that goes through it. */
    private void traceThrough(NodeId id) {
        int bits = topology.connectionsOf(id).bits();
        if (GraphNodeState.isJunction(bits)) {
            traceFrom(id);
            return;
        }
        // Straight: its run starts at the first junction behind it.
        int behind = Integer.numberOfTrailingZeros(bits), ahead = BranchlessTables.opposite(behind);
        long current = id.raw();
        while (true) {
            current = NodeId.stepRaw(current, behind);
            NodeId currentId = new NodeId(current);
            if (topology.denseIndexOf(currentId) < 0) {
                return;
            }
            int currentBits = topology.connectionsOf(currentId).bits();
            if (!GraphNodeState.has(currentBits, ahead)) {
                return;
            }
            if (GraphNodeState.isJunction(currentBits)) {
                traceSegment(currentId, ahead);
                return;
            }
        }
    }

    /** Makes the segments that start at a junction and are not there yet. */
    private void traceFrom(NodeId junction) {
        for (int rem = topology.connectionsOf(junction).bits(); rem != 0; rem &= rem - 1) {
            traceSegment(junction, Integer.numberOfTrailingZeros(rem));
        }
    }

    /** Live, unmodifiable view -- never copied. Do not mutate the graph while iterating it. */
    @Override
    public Collection<GraphSegment<T>> segments() {
        return segmentsView;
    }

    /**
     * Interior positions map 1:1 to a single segment, so that lookup is the
     * hot-path fast case. A pos that is itself a node (endpoint/junction)
     * is never in segmentByInteriorPos -- registerSegment only indexes
     * strictly interior path positions -- so it must fall back to
     * segmentsByEndpointDir. A junction touches multiple segments; any one
     * of them is a valid answer here.
     */
    @Override
    public GraphSegment<T> segmentAt(NodeId id) {
        GraphSegmentImpl<T> interior = segmentByInteriorPos.get(id.raw());
        if (interior != null) {
            return interior;
        }
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(id.raw());
        if (byDir == null) {
            return null;
        }
        for (int d = 0; d < DIRS; d++) {
            if (byDir[d] != null) {
                return byDir[d];
            }
        }
        return null;
    }

    @Override
    public Map<GraphSegment<T>, Integer> branchesAt(NodeId id) {
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(id.raw());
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

    private void removeSegmentsTouching(long idRaw) {
        // Every segment touching idRaw is indexed under it as an endpoint;
        // walk that array instead of scanning allSegments.
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(idRaw);
        if (byDir == null) {
            return;
        }
        for (int d = 0; d < DIRS; d++) {
            GraphSegmentImpl<T> s = byDir[d];
            if (s != null) {
                unregisterSegment(s);
            }
        }
    }

    private void unregisterSegment(GraphSegmentImpl<T> segment) {
        if (!tracking()) {
            structureVersion++;
        }
        if (tracking()) {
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
        removeEndpointEntry(segment.nodeA().raw(), segment);
        removeEndpointEntry(segment.nodeB().raw(), segment);
        int n = segment.positionCount();
        for (int i = 1; i < n - 1; i++) {
            long p = segment.rawPositionAt(i);
            if (segmentByInteriorPos.get(p) == segment) {
                segmentByInteriorPos.remove(p);
            }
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

    private void removeEndpointEntry(long endpointRaw, GraphSegmentImpl<T> segment) {
        GraphSegmentImpl<T>[] byDir = segmentsByEndpointDir.get(endpointRaw);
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
            segmentsByEndpointDir.remove(endpointRaw);
        }
    }

    private void traceSegment(NodeId start, int firstStep) {
        GraphSegmentImpl<T>[] startEndpoint = segmentsByEndpointDir.get(start.raw());
        if (startEndpoint != null && startEndpoint[firstStep] != null) {
            return;
        }

        long[] path = pathScratch;
        int count = 0;
        path[count++] = start.raw();

        long current = start.raw();
        int travelDir = firstStep;

        while (true) {
            long next = NodeId.stepRaw(current, travelDir);
            if (count == path.length) {
                path = pathScratch = java.util.Arrays.copyOf(path, path.length << 1);
            }
            path[count++] = next;

            NodeId nextId = new NodeId(next);
            int incoming = BranchlessTables.opposite(travelDir);
            if (topology.denseIndexOf(nextId) < 0) {
                return;
            }
            int nextBits = topology.connectionsOf(nextId).bits();
            if (!GraphNodeState.has(nextBits, incoming)) {
                // A node exists there but does not itself list a connection
                // back toward where we came from -- the link isn't
                // reciprocal, so there is no real pipe continuing through it.
                return;
            }

            if (GraphNodeState.isJunction(nextBits)) {
                registerSegment(path, count, start, firstStep, nextId, incoming);
                return;
            }

            int outgoing = GraphNodeState.outgoingOtherThan(nextBits, incoming);
            if (outgoing == -1) {
                return;
            }

            current = next;
            travelDir = outgoing;
        }
    }

    @SuppressWarnings("unchecked")
    private GraphSegmentImpl<T>[] endpointSlots(long endpointRaw) {
        GraphSegmentImpl<T>[] slots = segmentsByEndpointDir.get(endpointRaw);
        if (slots == null) {
            slots = (GraphSegmentImpl<T>[]) new GraphSegmentImpl[DIRS];
            segmentsByEndpointDir.put(endpointRaw, slots);
        }
        return slots;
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
        endpointSlots(segment.nodeA().raw())[dirAtA] = segment;
        endpointSlots(segment.nodeB().raw())[dirAtB] = segment;
        for (int i = 1, n = segment.positionCount() - 1; i < n; i++) {
            segmentByInteriorPos.put(segment.rawPositionAt(i), segment);
        }
    }
}
