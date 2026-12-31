package net.bichal.mods.celeris.pipeline.transit;

import net.bichal.mods.celeris.api.simd.VectorOperations;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.framework.ticking.IdleTickFilter;
import net.bichal.mods.celeris.graph.segmented.GraphSegment;
import net.bichal.mods.celeris.graph.segmented.SegmentedGraph;
import net.bichal.mods.celeris.physics.ChunkWorkers;
import net.bichal.mods.celeris.pipeline.PipelineSolver;

import java.util.Arrays;

/**
 * Moves items along the segments of a {@code SegmentedGraph<TransitPayload>}
 * and across its junctions.
 *
 * <p>Per tick, for every non-empty queue: (1) progress is advanced with one
 * {@code progress += speed} pass over the queue's flat arrays, through
 * {@link VectorOperations} for queues long enough to fill vector lanes (SIMD
 * when available, scalar otherwise; bit-identical either way, since it is one
 * IEEE add per item); (2) the queue is settled: nothing passes the exit or gets
 * closer than {@link TransitConfig#minSpacing()} to the item ahead; (3) heads
 * that reached the exit are routed. Idle networks cost almost nothing
 * ({@link IdleTickFilter}).
 *
 * <p>Segments are visited, and arrivals routed, in a canonical order derived
 * from their positions (kept in a sorted copy rebuilt only when the graph's
 * segments change), never in the graph's storage order. Only the order of
 * arrivals at the same node can change an outcome, and it is the same whatever
 * history built the graph (a reload, a different build order). The simulation
 * is deterministic: the same graph, queues and router state give the same
 * result tick after tick.
 *
 * <p>Queues are independent until their heads are routed, so with {@link #setWorkers} the pass over the
 * items of a big network is shared with worker threads; the routing stays on the calling thread, in the
 * same order, and the result is the same bit for bit.
 *
 * <p>A queue whose items are all pressed against the one ahead and the head against the exit (a network
 * whose consumers are full) is not walked again until something changes in it: its tick costs a few
 * operations, not one per item.
 *
 * <p>Nothing here allocates per tick once the scratch arrays have grown. A
 * single thread (the graph's) must call every method.
 */
public final class TransitSolver implements PipelineSolver {

    /** {@code progress[i] += speed[i]} for {@code i < length}. Injectable so tests can compare against a plain loop. */
    @FunctionalInterface
    public interface ProgressAdvance {
        void add(float[] progress, float[] speed, int length);
    }

    private final TransitConfig config;
    private final JunctionRouter router;
    private final TransitEndpoints endpoints;
    private final TransitMigrator migrator;
    private static final ProgressAdvance DEFAULT_ADVANCE = VectorOperations::addInPlace;
    private final ProgressAdvance advance;
    private final IdleTickFilter idle = new IdleTickFilter();

    private SegmentedGraph<TransitPayload> graph;
    private TransitEvents events;
    private long tickCount;
    private int liveItems;

    private GraphSegment<TransitPayload>[] ordered = newSegmentArray(0);
    private int orderedCount;
    private long orderedVersion = Long.MIN_VALUE;

    // Queues whose head reached the exit this tick, in the order they are routed.
    private int[] arrivals = new int[32];
    private TransitQueue[] arrivalQueue = new TransitQueue[32];
    // Two entries per ordered segment, forward first. Filled only for exits we reach.
    private short[] exits = new short[0];
    private int arrivalCount;

    /** Below this many items a plain loop beats a vector call. */
    private static final int VECTOR_MIN_ITEMS = 64;
    /** Items in flight from which sharing the pass with workers pays for waking them. */
    public static final int DEFAULT_PARALLEL_MIN_ITEMS = 200_000;

    private boolean skipSettled = true;
    private ChunkWorkers workers;
    private int parallelMinItems = DEFAULT_PARALLEL_MIN_ITEMS;
    private final ChunkWorkers.ChunkTask stepTask = this::stepChunk;
    private boolean[] reached = new boolean[0];
    private int stepUnit = 1;

    private int branchMask;
    private final SegmentedGraph.SegmentVisitor<TransitPayload> maskCollector =
            (segment, direction) -> branchMask |= 1 << direction;

    /**
     * Without a migrator, items on segments the graph removes or reshapes are dropped without a
     * {@link TransitMigrator.LostSink} call or an event: pass a {@link TransitMigrator} (also given to the graph) when
     * the network can change while items are in flight.
     */
    public TransitSolver(TransitConfig config, JunctionRouter router, TransitEndpoints endpoints) {
        this(config, router, endpoints, null, DEFAULT_ADVANCE);
    }

    /**
     * @param migrator optional; pass the same instance given to the graph. Its
     *                 orphaned items are reported as lost at the start of the next tick.
     */
    public TransitSolver(TransitConfig config, JunctionRouter router, TransitEndpoints endpoints,
                         TransitMigrator migrator) {
        this(config, router, endpoints, migrator, DEFAULT_ADVANCE);
    }

    public TransitSolver(TransitConfig config, JunctionRouter router, TransitEndpoints endpoints,
                         TransitMigrator migrator, ProgressAdvance advance) {
        this.config = config;
        this.router = router;
        this.endpoints = endpoints;
        this.migrator = migrator;
        this.advance = advance;
    }

    /**
     * The network whose items this solver moves. Those already on it count as travelling, so state restored
     * into the graph ({@code SegmentStateIO}) is restored before this call, or {@link #recountItems} follows it.
     */
    public void bind(SegmentedGraph<TransitPayload> graph) {
        this.graph = graph;
        this.orderedVersion = Long.MIN_VALUE;
        recountItems();
    }

    /** Counts the items again, with those that wait in the migrator, after they were put on the graph by something other than this solver, like a {@code TransitStateCodec}. */
    public void recountItems() {
        int items = 0;
        for (int i = 0, n = graph == null ? 0 : graph.segmentCount(); i < n; i++) {
            TransitPayload payload = graph.segmentByIndex(i).payload();
            items += payload.forward().size() + payload.backward().size();
        }
        liveItems = migrator == null ? items : items + migrator.orphanCount(); // which the next tick takes off
        idle.forceWake();
    }

    public void setEvents(TransitEvents events) {
        this.events = events;
    }

    /**
     * Whether queues that cannot move are skipped (the default). Turning it off makes every tick walk every
     * item, which gives the same result and exists to check that.
     */
    public void setSkipSettled(boolean skip) {
        this.skipSettled = skip;
    }

    /**
     * Shares the per-tick pass over the items with {@code workers} while at least {@code minItems} are in
     * flight. Optional: without it, or with {@code null}, one thread does everything. The result is identical
     * either way. Workers are not owned: the solver never closes them, and if they are busy with another run
     * the tick simply runs on the calling thread.
     */
    public void setWorkers(ChunkWorkers workers, int minItems) {
        this.workers = workers;
        this.parallelMinItems = Math.max(1, minItems);
    }

    public long tickCount() {
        return tickCount;
    }

    /** Items currently travelling (inserted and neither delivered nor lost). */
    public int liveItems() {
        return liveItems;
    }

    /**
     * Puts an item on the segment leaving {@code node} in {@code direction}, at its
     * entry end. Returns false (item not taken) if there is no such segment or its
     * entry is full.
     */
    public boolean insert(NodeId node, int direction, int handle, float speed) {
        checkSpeed(speed);
        if (graph == null) {
            return false;
        }
        GraphSegment<TransitPayload> segment = graph.branchAt(node, direction);
        if (segment == null) {
            return false;
        }
        if (!enter(segment, isForwardFrom(segment, node.raw(), direction), handle, speed, 0f)) {
            return false;
        }
        liveItems++;
        idle.forceWake();
        return true;
    }

    /** An item that goes back, or whose place is not a number, never gets to the exit, and lets none in behind it. */
    private static void checkSpeed(float speed) {
        if (!(speed >= 0f) || !Float.isFinite(speed)) {
            throw new IllegalArgumentException("speed must be finite and not negative");
        }
    }

    public boolean insert(NodeId node, int direction, int handle) {
        return insert(node, direction, handle, config.defaultSpeed());
    }

    /**
     * Changes the speed of the item at {@code index} (0 = head) in one direction of a segment. The item keeps
     * its place; {@link TransitEvents#itemSpeedChanged} tells mirrors about it.
     */
    public void setItemSpeed(GraphSegment<TransitPayload> segment, boolean forward, int index, float speed) {
        checkSpeed(speed);
        TransitQueue queue = forward ? segment.payload().forward() : segment.payload().backward();
        queue.setSpeedAt(index, speed);
        if (events != null) {
            events.itemSpeedChanged(segment.id(), forward, queue.handleAt(index), speed, queue.progressAt(index), tickCount);
        }
    }

    @Override
    public void tick() {
        if (graph == null) {
            return;
        }
        if (migrator != null) {
            liveItems -= migrator.flushOrphans();
        }
        tickCount++;
        if (!idle.shouldTick(liveItems > 0)) {
            return;
        }

        arrivalCount = 0;
        refreshOrder();
        if (workers == null || liveItems < parallelMinItems || orderedCount < 2 || !stepInParallel()) {
            for (int i = 0, segments = orderedCount; i < segments; i++) {
                GraphSegment<TransitPayload> segment = ordered[i];
                TransitPayload payload = segment.payload();
                if (payload.forward().size > 0) {
                    step(payload.forward(), segment.length(), 2 * i);
                }
                if (payload.backward().size > 0) {
                    step(payload.backward(), segment.length(), 2 * i + 1);
                }
            }
        }
        routeArrivals();
    }

    /** The pass over every queue on the workers; arrivals are then noted in segment order, as the plain loop would. False if the workers were busy. */
    private boolean stepInParallel() {
        int segments = orderedCount;
        if (reached.length < segments * 2) {
            reached = new boolean[segments * 2];
        }
        stepUnit = Math.max(1, segments / ((workers.threadCount() + 1) * 4));
        if (!workers.tryRun(stepTask, (segments + stepUnit - 1) / stepUnit)) {
            return false;
        }
        for (int i = 0; i < segments; i++) {
            if (reached[2 * i]) {
                reached[2 * i] = false;
                addArrival(ordered[i].payload().forward(), 2 * i);
            }
            if (reached[2 * i + 1]) {
                reached[2 * i + 1] = false;
                addArrival(ordered[i].payload().backward(), 2 * i + 1);
            }
        }
        return true;
    }

    private void stepChunk(int chunk) {
        int end = Math.min(orderedCount, (chunk + 1) * stepUnit);
        for (int i = chunk * stepUnit; i < end; i++) {
            GraphSegment<TransitPayload> segment = ordered[i];
            TransitPayload payload = segment.payload();
            float length = segment.length();
            if (payload.forward().size > 0) {
                reached[2 * i] = advanceQueue(payload.forward(), length);
            }
            if (payload.backward().size > 0) {
                reached[2 * i + 1] = advanceQueue(payload.backward(), length);
            }
        }
    }

    @Override
    public boolean isIdle() {
        return graph == null || liveItems <= 0;
    }

    @Override
    public String name() {
        return "item transit";
    }

    @SuppressWarnings("unchecked")
    private static <T> GraphSegment<T>[] newSegmentArray(int n) {
        return (GraphSegment<T>[]) new GraphSegment[n];
    }

    /** Re-sorts the segment copy when the graph's segments changed since the last tick. */
    private void refreshOrder() {
        long version = graph.structureVersion();
        if (version == orderedVersion) {
            return;
        }
        orderedVersion = version;
        if (migrator == null) {
            recountItems(); // those on segments that are gone went with them
        }
        router.networkChanged(node -> graph.segmentAt(new NodeId(node)) != null);
        orderedCount = graph.segmentCount();
        exits = new short[2 * orderedCount];
        ordered = newSegmentArray(orderedCount);
        for (int i = 0; i < orderedCount; i++) {
            ordered[i] = graph.segmentByIndex(i);
        }
        Arrays.sort(ordered, GraphSegment.BY_START);
    }

    /** Advances one queue by a tick and settles it; queues whose head reached the exit are noted for routing. */
    private void step(TransitQueue queue, float length, int exit) {
        if (advanceQueue(queue, length)) {
            addArrival(queue, exit);
        }
    }

    /**
     * Moves the items of one queue a tick and applies the spacing rule. Touches nothing outside the queue.
     *
     * @return whether the head reached the exit and must be routed
     */
    private boolean advanceQueue(TransitQueue queue, float length) {
        int size = queue.size;
        float[] progress = queue.progress;
        int first = queue.head;
        if (queue.settled && skipSettled) {
            // Nothing can move, so the pass below would only recompute the overshoot the head would have.
            float head = progress[first] + queue.speed[first];
            queue.carry = head > length ? head - length : 0f;
            return true;
        }
        if (size == 1) {
            float p = progress[first] + queue.speed[first];
            progress[first] = p > length ? length : p;
            queue.carry = p > length ? p - length : 0f;
            queue.settled = !(p < length) && !queue.oddSpeed;
            return !(p < length);
        }
        if (size >= VECTOR_MIN_ITEMS && (first == 0 || advance != DEFAULT_ADVANCE)) {
            // Injected advance functions expect the live range to start at zero.
            if (first != 0) {
                queue.compact();
                first = 0;
            }
            advance.add(progress, queue.speed, size);
        } else {
            float[] speed = queue.speed;
            for (int i = first, end = first + size; i < end; i++) {
                progress[i] = progress[i] + speed[i];
            }
        }

        float spacing = config.minSpacing();
        float limit = length;
        if (progress[first] < length) {
            // The head is still on its way, so the queue cannot be settled: the plain pass.
            queue.carry = 0f;
            queue.settled = false;
            for (int i = first, end = first + size; i < end; i++) {
                float p = progress[i];
                if (p > limit) {
                    p = limit;
                }
                progress[i] = p;
                limit = p - spacing;
                if (limit < 0f) {
                    limit = 0f;
                }
            }
            return false;
        }
        queue.carry = progress[first] > length ? progress[first] - length : 0f;
        boolean pressed = true;
        for (int i = first, end = first + size; i < end; i++) {
            float p = progress[i];
            if (p > limit) {
                p = limit;
            } else if (p < limit) {
                pressed = false;
            }
            progress[i] = p;
            limit = p - spacing;
            if (limit < 0f) {
                limit = 0f;
            }
        }
        queue.settled = pressed && !queue.oddSpeed;
        return true;
    }

    private void addArrival(TransitQueue queue, int exit) {
        if (arrivalCount == arrivals.length) {
            arrivals = Arrays.copyOf(arrivals, arrivalCount << 1);
            arrivalQueue = Arrays.copyOf(arrivalQueue, arrivalCount << 1);
        }
        arrivalQueue[arrivalCount] = queue;
        arrivals[arrivalCount++] = exit;
    }

    private void routeArrivals() {
        for (int a = 0; a < arrivalCount; a++) {
            int exit = arrivals[a];
            TransitQueue queue = arrivalQueue[a];
            GraphSegment<TransitPayload> segment = ordered[exit >>> 1];
            boolean forward = (exit & 1) == 0;
            float length = segment.length();
            while (queue.size > 0 && queue.progress[queue.head] >= length) {
                if (!routeHead(queue, segment, forward, exit)) {
                    if (!queue.blocked) {
                        queue.blocked = true;
                        if (events != null) {
                            events.queueBlocked(segment.id(), forward, true, tickCount);
                        }
                    }
                    break;
                }
            }
            arrivalQueue[a] = null;
        }
    }

    private boolean routeHead(TransitQueue queue, GraphSegment<TransitPayload> segment, boolean forward, int exit) {
        NodeId node = forward ? segment.nodeB() : segment.nodeA();
        long exitRaw = node.raw();
        int info = graph.structureVersion() == orderedVersion ? exits[exit] : 0;
        if (info == 0) {
            int prev = forward ? segment.positionCount() - 2 : 1;
            int incoming = NodeId.directionTo(exitRaw, segment.rawPositionAt(prev));
            branchMask = 0;
            graph.forEachBranchAt(node, maskCollector);
            info = ((incoming + 1) << 6) | branchMask;
            exits[exit] = (short) info;
        }
        int fromDir = (info >>> 6) - 1;
        int branches = info & 63;
        int candidates = (branches | endpoints.terminalMask(exitRaw)) & ~(1 << fromDir);
        if (candidates == 0) {
            return false;
        }

        int handle = queue.handle[queue.head];
        float speed = queue.speed[queue.head];
        float carry = queue.carry;
        for (int mask = candidates; mask != 0; ) {
            int dir = router.route(exitRaw, fromDir, handle, mask);
            if (dir < 0 || dir > 5 || (mask & (1 << dir)) == 0) {
                return false;
            }
            boolean moved;
            int reason;
            if ((branches & (1 << dir)) != 0) {
                GraphSegment<TransitPayload> next = graph.branchAt(node, dir);
                moved = enter(next, isForwardFrom(next, exitRaw, dir), handle, speed, carry);
                reason = TransitEvents.LEFT_TRANSFERRED;
            } else {
                moved = endpoints.deliver(exitRaw, dir, handle);
                if (moved) {
                    liveItems--;
                }
                reason = TransitEvents.LEFT_DELIVERED;
            }
            if (moved) {
                router.committed(exitRaw, dir, handle);
                if (events != null) {
                    if (queue.blocked) {
                        events.queueBlocked(segment.id(), forward, false, tickCount);
                    }
                    events.itemLeft(segment.id(), forward, handle, reason, tickCount);
                }
                queue.removeHead();
                return true;
            }
            mask &= ~(1 << dir);
        }
        return false;
    }

    /** Appends an item at the entry end of {@code segment}, honouring capacity and spacing. */
    private boolean enter(GraphSegment<TransitPayload> segment, boolean forward, int handle, float speed, float carry) {
        TransitPayload payload = segment.payload();
        TransitQueue queue = forward ? payload.forward() : payload.backward();
        float spacing = config.minSpacing();
        float length = segment.length();
        if (queue.size >= (int) (length / spacing) + 1) {
            return false;
        }
        float limit = queue.size == 0 ? length : queue.progress[queue.head + queue.size - 1] - spacing;
        if (limit < 0f) {
            return false;
        }
        float progress = Math.min(carry, limit);
        queue.addTail(handle, speed, progress);
        if (events != null) {
            events.itemEntered(segment.id(), forward, handle, speed, progress, tickCount);
        }
        return true;
    }

    /** Whether leaving {@code nodeRaw} in {@code direction} along {@code segment} is its A-to-B way. */
    private static boolean isForwardFrom(GraphSegment<TransitPayload> segment, long nodeRaw, int direction) {
        return segment.nodeA().raw() == nodeRaw && segment.rawPositionAt(1) == NodeId.stepRaw(nodeRaw, direction);
    }
}
