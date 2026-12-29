import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopologyImpl;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.graph.segmented.GraphSegment;
import net.bichal.mods.celeris.graph.segmented.PayloadMigrator;
import net.bichal.mods.celeris.graph.segmented.SegmentedGraphImpl;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Whatever changes a network one block at a time, it ends up with the segments it would have if it were built at once. */
class SegmentedGraphMutationTest {

    private static SegmentedGraphImpl<Object> graph(PayloadMigrator<Object> migrator) {
        return new SegmentedGraphImpl<>(new NetworkTopologyImpl(), Object::new, migrator);
    }

    /** Each segment by the blocks it goes through, from the end that comes first. */
    private static TreeSet<String> runs(SegmentedGraphImpl<Object> graph) {
        TreeSet<String> runs = new TreeSet<>();
        for (GraphSegment<Object> segment : graph.segments()) {
            long[] path = new long[segment.positionCount()];
            for (int i = 0; i < path.length; i++) {
                path[i] = segment.rawPositionAt(i);
            }
            long[] back = path.clone();
            for (int i = 0; i < back.length; i++) {
                back[i] = path[path.length - 1 - i];
            }
            runs.add(Arrays.compare(path, back) <= 0 ? Arrays.toString(path) : Arrays.toString(back));
        }
        assertEquals(graph.segmentCount(), runs.size(), "a run is there twice");
        return runs;
    }

    @Test
    void theBlockThatClosesAGapMakesTheRunThroughIt() {
        SegmentedGraphImpl<Object> graph = graph(null);
        NodeId left = NodeId.pack(0, 0, 0), middle = NodeId.pack(1, 0, 0), right = NodeId.pack(2, 0, 0);
        graph.addNode(left, GraphTestSupport.dirs(GraphTestSupport.EAST));
        graph.addNode(right, GraphTestSupport.dirs(GraphTestSupport.WEST));
        graph.addNode(middle, GraphTestSupport.dirs(GraphTestSupport.EAST, GraphTestSupport.WEST));
        assertEquals(1, graph.segmentCount());
        graph.addNode(middle, GraphTestSupport.dirs(GraphTestSupport.EAST, GraphTestSupport.WEST));
        assertEquals(1, graph.segmentCount(), "the same once more");
        graph.updateConnections(middle, ConnectionMask.of(0));
        assertEquals(0, graph.segmentCount());
        graph.updateConnections(middle, GraphTestSupport.dirs(GraphTestSupport.EAST, GraphTestSupport.WEST));
        assertEquals(1, graph.segmentCount());
    }

    /** As when a chunk is told of again: nothing has changed, so nothing on the way is lost. */
    @Test
    void theSameNodesOnceMoreKeepWhatIsInThem() {
        SegmentedGraphImpl<Object> graph = graph(null);
        long[] ids = {NodeId.pack(0, 0, 0).raw(), NodeId.pack(1, 0, 0).raw()};
        int[] masks = {1 << GraphTestSupport.EAST, 1 << GraphTestSupport.WEST};
        graph.addNodes(ids, masks, 2);
        Object payload = graph.segmentByIndex(0).payload();
        long version = graph.structureVersion();
        graph.addNodes(ids, masks, 2);
        assertSame(payload, graph.segmentByIndex(0).payload());
        assertEquals(version, graph.structureVersion());
    }

    /** Also: what a change does not concern stays the very same segment, with its payload. */
    @Test
    void anyChangeLeavesWhatBuildingAtOnceWould() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            for (int seed = 0; seed < 400; seed++) {
                Random random = new Random(seed);
                boolean migrates = random.nextBoolean();
                int[] told = new int[1];
                SegmentedGraphImpl<Object> graph = graph(!migrates ? null : (removed, created) -> told[0] += removed.size() + created.size());
                Map<Long, Integer> nodes = new TreeMap<>();
                int side = 2 + random.nextInt(3);
                for (int step = 0; step < 120; step++) {
                    NodeId id = NodeId.pack(random.nextInt(side), random.nextInt(side), random.nextInt(2));
                    // Mostly straight ones, which are what can go wrong.
                    int bits = random.nextInt(4) == 0 ? random.nextInt(64) : 1 << random.nextInt(6) | 1 << random.nextInt(6);
                    Map<GraphSegment<Object>, Object> before = new IdentityHashMap<>();
                    graph.segments().forEach(segment -> before.put(segment, segment.payload()));
                    TreeSet<String> runsBefore = runs(graph);
                    switch (random.nextInt(5)) {
                        case 0 -> {
                            graph.removeNode(id);
                            nodes.remove(id.raw());
                        }
                        case 1 -> {
                            if (nodes.containsKey(id.raw())) {
                                graph.updateConnections(id, ConnectionMask.of(bits));
                                nodes.put(id.raw(), bits);
                            }
                        }
                        case 2 -> { // several at once, of which some are there as they are said to be
                            int count = 1 + random.nextInt(6);
                            long[] ids = new long[count];
                            int[] masks = new int[count];
                            for (int i = 0; i < count; i++) {
                                ids[i] = NodeId.pack(random.nextInt(side), random.nextInt(side), random.nextInt(2)).raw();
                                masks[i] = random.nextBoolean() ? nodes.getOrDefault(ids[i], bits) : 1 << random.nextInt(6) | 1 << random.nextInt(6);
                                nodes.put(ids[i], masks[i]);
                            }
                            graph.addNodes(ids, masks, count);
                        }
                        default -> {
                            graph.addNode(id, ConnectionMask.of(bits));
                            nodes.put(id.raw(), bits);
                        }
                    }
                    SegmentedGraphImpl<Object> atOnce = graph(null);
                    atOnce.addNodes(nodes.keySet().stream().mapToLong(Long::longValue).toArray(),
                            nodes.values().stream().mapToInt(Integer::intValue).toArray(), nodes.size());
                    TreeSet<String> expected = runs(atOnce), runs = runs(graph);
                    assertEquals(expected, runs, "seed " + seed + ", step " + step);
                    List<GraphSegment<Object>> kept = new ArrayList<>();
                    graph.segments().forEach(segment -> {
                        if (before.containsKey(segment)) {
                            assertSame(before.get(segment), segment.payload());
                            kept.add(segment);
                        }
                    });
                    if (migrates) {
                        runsBefore.retainAll(runs);
                        assertEquals(runsBefore.size(), kept.size(), "a run that is as before is another segment, seed " + seed + ", step " + step);
                    }
                }
            }
        });
    }
}
