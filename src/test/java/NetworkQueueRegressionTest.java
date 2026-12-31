import net.bichal.mods.celeris.core.concurrency.MpscRingBuffer;
import net.bichal.mods.celeris.core.dirty.LongRingDirtyQueue;
import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopologyImpl;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.framework.async.AsyncResultQueue;
import net.bichal.mods.celeris.graph.segmented.SegmentedGraphImpl;
import net.bichal.mods.celeris.pipeline.transit.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetworkQueueRegressionTest {
    @Test
    void aClosedStraightLoopHasNoJunctionUntilOneNodeChanges() {
        var topology = new NetworkTopologyImpl();
        var graph = new SegmentedGraphImpl<>(topology, Object::new);
        long[] ids = new long[4096];
        int[] masks = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = NodeId.packRaw(0, i, 0);
            masks[i] = 3;
        }
        graph.addNodes(ids, masks, ids.length - 1);
        graph.addNode(new NodeId(ids[4095]), ConnectionMask.of(3));
        assertEquals(0, graph.segmentCount());
        NodeId start = new NodeId(0);
        graph.updateConnections(start, ConnectionMask.of(7));
        assertEquals(1, graph.segmentCount());
        var loop = graph.branchAt(start, 0);
        assertSame(loop, graph.branchAt(start, 1));
        assertEquals(4096, loop.length());
        NodeId middle = new NodeId(ids[2048]);
        assertSame(loop, graph.segmentAt(middle));
        assertNull(graph.branchAt(middle, 0));
        int index = topology.denseIndexOf(middle);
        graph.removeNode(middle);
        assertNull(graph.segmentAt(start));
        assertEquals(0, topology.connectionBitsAt(index));
        assertEquals(-1, topology.neighborInDirection(index, 0));
        NodeId other = NodeId.pack(8, 0, 0);
        graph.addNode(other, ConnectionMask.NONE);
        assertEquals(index, topology.denseIndexOf(other));
        assertNull(graph.segmentAt(other));
    }

    @Test
    void blockedExitSeesNewBranchesAndLiveTerminals() {
        var graph = new SegmentedGraphImpl<>(new NetworkTopologyImpl(), TransitPayload::new);
        graph.addNodes(new long[]{0, NodeId.packRaw(1, 0, 0)}, new int[]{32, 49}, 2);
        var received = new ArrayList<Integer>();
        int[] terminal = {0};
        var solver = new TransitSolver(TransitConfig.defaults(), new RoundRobinRouter(), new TransitEndpoints() {
            public int terminalMask(long node) {
                return terminal[0];
            }

            public boolean deliver(long node, int direction, int handle) {
                return received.add(handle);
            }
        });
        solver.bind(graph);
        assertTrue(solver.insert(new NodeId(0), 5, 13, 1f));
        solver.tick();
        solver.tick();
        assertTrue(graph.branchAt(new NodeId(0), 5).payload().forward().isBlocked());
        graph.addNode(NodeId.pack(2, 0, 0), ConnectionMask.of(16));
        solver.tick();
        assertTrue(graph.branchAt(new NodeId(0), 5).payload().isEmpty());
        solver.tick();
        assertTrue(received.isEmpty());
        terminal[0] = 1;
        solver.tick();
        assertEquals(List.of(13), received);
    }

    @Test
    void outOfOrderPublicationsNeverExposeThePreviousLap() {
        try (var ring = new MpscRingBuffer(2, 8)) {
            long[] pair = new long[2];
            for (int i = 0; i < 4096; i += 2) {
                long first = ring.reserveSlot();
                long second = ring.reserveSlot();
                ring.publishReserved(second, i + 1);
                assertFalse(ring.hasNext());
                assertEquals(0, ring.tryConsumeBatch(pair, 0, 2));
                ring.publishReserved(first, i);
                assertEquals(2, ring.tryConsumeBatch(pair, 0, 2));
                assertEquals(i, pair[0]);
                assertEquals(i + 1, pair[1]);
            }
        }
    }

    @Test
    void closingFullQueuesAlsoRejectsDuplicatesAndOffers() {
        var dirty = new LongRingDirtyQueue(1);
        dirty.markDirty(31);
        dirty.markDirty(Integer.MAX_VALUE);
        dirty.close();
        assertThrows(IllegalStateException.class, () -> dirty.markDirty(31));
        var async = new AsyncResultQueue<String>(1);
        assertTrue(async.offer("a"));
        async.close();
        assertThrows(IllegalStateException.class, () -> async.offer("b"));
    }

    @Test
    void duplicateMarksPublishTheLastValue() throws InterruptedException {
        try (var queue = new LongRingDirtyQueue(32)) {
            int[] values = new int[2048];
            for (int i = 0; i < values.length; i++) queue.markDirty(i);
            Thread producer = new Thread(() -> {
                for (int i = 0; i < values.length; i++) {
                    values[i] = i + 1;
                    queue.markDirty(i);
                }
            });
            producer.start();
            int[] observed = new int[values.length];
            for (int i = 0; i < values.length; i++) {
                int next = queue.poll();
                if (next >= 0) observed[next] = values[next];
            }
            producer.join();
            for (int next; (next = queue.poll()) >= 0; ) observed[next] = values[next];
            assertArrayEquals(values, observed);
        }
    }
}
