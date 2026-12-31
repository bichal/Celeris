import net.bichal.mods.celeris.core.dirty.LongRingDirtyQueue;
import net.bichal.mods.celeris.core.memory.backend.HeapMemoryBackend;
import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopologyImpl;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.graph.discrete.DiscreteGraphImpl;
import net.bichal.mods.celeris.graph.discrete.DiscreteNodeStore;
import net.bichal.mods.celeris.graph.discrete.PropagationBudget;
import net.bichal.mods.celeris.pipeline.discrete.EventDrivenPipelineSolverImpl;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Minimal reference test for the discrete/event-driven paradigm: a 20-node
 * straight line fed a level-15 source at one end must attenuate by exactly
 * one level per hop and settle in a single tick() call (one straight run,
 * no fan-out, discovered fully within PropagationBudget.standard()).
 */
@SuppressWarnings("unused")
class DiscreteGraphReferenceTest {

    // Direction ordinal order, matching BranchlessTables: 0=DOWN, 1=UP, 2=NORTH, 3=SOUTH, 4=WEST, 5=EAST.
    private static final int WEST = 4;
    private static final int EAST = 5;

    private DiscreteGraphImpl newGraph() {
        return newGraph(PropagationBudget.standard());
    }

    private DiscreteGraphImpl newGraph(PropagationBudget budget) {
        NetworkTopologyImpl topology = new NetworkTopologyImpl();
        DiscreteNodeStore nodes = new DiscreteNodeStore(new HeapMemoryBackend(), 64);
        LongRingDirtyQueue dirtyQueue = new LongRingDirtyQueue();
        return new DiscreteGraphImpl(topology, nodes, dirtyQueue, budget);
    }

    @Test
    void twentyNodeLineAttenuatesFifteenToZeroAndStaysFlatBeyondRange() {
        DiscreteGraphImpl graph = newGraph();

        NodeId[] line = new NodeId[20];
        for (int i = 0; i < line.length; i++) {
            line[i] = NodeId.pack(i, 0, 0);
        }
        for (int i = 0; i < line.length; i++) {
            int bits = 0;
            if (i > 0) bits |= 1 << WEST;
            if (i < line.length - 1) bits |= 1 << EAST;
            graph.addNode(line[i], ConnectionMask.of(bits), i == 0);
        }

        EventDrivenPipelineSolverImpl pipeline = new EventDrivenPipelineSolverImpl(graph.solver(), graph.dirtyQueue());

        graph.setSourceLevel(line[0], 15);
        pipeline.tick();

        for (int i = 0; i < 16; i++) {
            assertEquals(15 - i, graph.signalLevelAt(line[i]), "Node at distance " + i + " should read 15 - " + i);
        }
        for (int i = 16; i < line.length; i++) {
            assertEquals(0, graph.signalLevelAt(line[i]), "Node at distance " + i + " (beyond range 15) should read 0");
        }

        assertTrue(pipeline.isIdle(), "Network should settle within a single tick() call");
    }

    @Test
    void aSourceReportsItsOwnLevelAndStopsBeingOneWhenCleared() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0);
        NodeId b = NodeId.pack(1, 0, 0);
        graph.addNode(a, ConnectionMask.of(1 << EAST), false);
        graph.addNode(b, ConnectionMask.of(1 << WEST), false);
        EventDrivenPipelineSolverImpl pipeline = new EventDrivenPipelineSolverImpl(graph.solver(), graph.dirtyQueue());
        pipeline.tick();
        Map<NodeId, Integer> heard = new HashMap<>();
        graph.addListener((id, before, after) -> heard.put(id, after));

        graph.setSourceLevel(a, 15);
        assertEquals(Map.of(a, 15), heard, "its own level at once");
        assertTrue(graph.isSource(a));
        pipeline.tick();
        assertEquals(Map.of(a, 15, b, 14), heard);

        graph.setSourceLevel(b, 0); // a source at 0 is still a source: its neighbor does not power it
        pipeline.tick();
        assertEquals(0, graph.signalLevelAt(b));
        graph.clearSource(b);
        assertFalse(graph.isSource(b));
        pipeline.tick();
        assertEquals(14, graph.signalLevelAt(b));

        graph.clearSource(a);
        for (int i = 0; i < 20; i++) {
            pipeline.tick();
        }
        assertEquals(Map.of(a, 0, b, 0), heard, "nothing powers them any more");
    }

    @Test
    void idleDirtyQueueShortCircuitsPropagateToZeroWork() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0);
        graph.addNode(a, ConnectionMask.NONE, true);
        graph.solver().propagate(); // drains the initial dirty mark from addNode

        assertTrue(graph.dirtyQueue().isIdle());
        assertEquals(0, graph.solver().propagate(), "An idle dirty queue must short-circuit propagate() to zero work");
    }

    /** Two that feed each other go out at once, and nobody hears of the levels in between. */
    @Test
    void aLoopWithoutItsSourceGoesDarkInOnePass() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0), b = NodeId.pack(1, 0, 0), c = NodeId.pack(2, 0, 0);
        graph.addNode(a, ConnectionMask.of(1 << EAST), true);
        graph.addNode(b, ConnectionMask.of(1 << EAST | 1 << WEST), false);
        graph.addNode(c, ConnectionMask.of(1 << WEST), false);
        graph.setSourceLevel(a, 15);
        graph.solver().propagate();
        List<String> heard = new ArrayList<>();
        graph.addListener((id, before, after) -> heard.add(id.raw() + ": " + before + " to " + after));

        graph.removeNode(a);
        graph.solver().propagate();
        assertEquals(List.of(b.raw() + ": 14 to 0", c.raw() + ": 13 to 0"), heard);
        assertTrue(graph.dirtyQueue().isIdle());
    }

    @Test
    void addingANodeAgainTellsWhatItLost() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0), b = NodeId.pack(1, 0, 0);
        graph.addNode(a, ConnectionMask.of(1 << EAST), true);
        graph.addNode(b, ConnectionMask.of(1 << WEST), false);
        graph.setSourceLevel(a, 11);
        graph.solver().propagate();
        Map<NodeId, Integer> heard = new HashMap<>();
        graph.addListener((id, before, after) -> heard.put(id, after));
        graph.addNode(b, ConnectionMask.NONE, false);
        graph.solver().propagate();
        assertEquals(Map.of(b, 0), heard);
        graph.addNode(a, ConnectionMask.of(1 << EAST), true);
        assertEquals(Map.of(a, 0, b, 0), heard);
    }

    /** The listener is told when the graph is as it will be, so it may change it. */
    @Test
    void aListenerMayAddNodes() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0), b = NodeId.pack(1, 0, 0), far = NodeId.pack(9, 0, 0), next = NodeId.pack(10, 0, 0);
        graph.addNode(a, ConnectionMask.of(1 << EAST), true);
        graph.addNode(b, ConnectionMask.of(1 << WEST), false);
        graph.addNode(far, ConnectionMask.of(1 << EAST), false);
        graph.addNode(next, ConnectionMask.of(1 << WEST), false);
        graph.setSourceLevel(a, 15);
        graph.solver().propagate();
        Map<NodeId, Integer> levels = new HashMap<>(Map.of(b, 14));
        graph.addListener((id, before, after) -> {
            levels.put(id, after);
            if (id.equals(a)) {
                graph.addNode(far, ConnectionMask.of(1 << EAST), false);
            }
        });
        graph.addNode(a, ConnectionMask.NONE, false);
        graph.solver().propagate();
        assertEquals(Map.of(a, 0, b, 0), levels);
    }

    /** What it does while it hears of a pass is told after it, and not in place of what is still to be heard. */
    @Test
    void aListenerHearsOfThePassAsItWas() {
        DiscreteGraphImpl graph = newGraph();
        NodeId a = NodeId.pack(0, 0, 0), b = NodeId.pack(1, 0, 0), c = NodeId.pack(2, 0, 0);
        graph.addNode(a, ConnectionMask.of(1 << EAST), true);
        graph.addNode(b, ConnectionMask.of(1 << EAST | 1 << WEST), false);
        graph.addNode(c, ConnectionMask.of(1 << WEST), false);
        List<String> heard = new ArrayList<>();
        graph.addListener((id, before, after) -> {
            heard.add((id.equals(b) ? "b" : id.equals(c) ? "c" : "a") + " " + before + " to " + after);
            if (id.equals(b) && after == 14) {
                graph.updateConnections(c, ConnectionMask.NONE);
                assertEquals(0, graph.solver().propagate(), "not within another one");
            }
        });
        graph.setSourceLevel(a, 15);
        graph.solver().propagate();
        graph.solver().propagate();
        assertEquals(List.of("a 0 to 15", "b 0 to 14", "c 0 to 13", "c 13 to 0"), heard);
    }

    /** Against levels worked out from nothing after each change, with room for everything in a pass and for next to nothing. */
    @Test
    void anyChangeLeavesTheLevelsThatTheSourcesGive() {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            DiscreteGraphImpl graph = newGraph(new PropagationBudget(seed % 3 == 0 ? 1 + random.nextInt(4) : 4096));
            EventDrivenPipelineSolverImpl pipeline = new EventDrivenPipelineSolverImpl(graph.solver(), graph.dirtyQueue());
            Map<NodeId, Integer> masks = new HashMap<>(), sources = new HashMap<>(), heard = new HashMap<>();
            graph.addListener((id, before, after) -> {
                assertEquals(before, heard.getOrDefault(id, 0), "what it had is what was last heard");
                heard.put(id, after);
            });
            int side = 2 + random.nextInt(5);
            for (int step = 0; step < 150; step++) {
                NodeId id = NodeId.pack(random.nextInt(side), random.nextInt(side), random.nextInt(2));
                int bits = random.nextInt(64) | random.nextInt(64);
                switch (random.nextInt(6)) {
                    case 0 -> {
                        graph.removeNode(id);
                        masks.remove(id);
                        sources.remove(id);
                        heard.remove(id);
                    }
                    case 1 -> {
                        if (masks.containsKey(id)) {
                            graph.updateConnections(id, ConnectionMask.of(bits));
                            masks.put(id, bits);
                        }
                    }
                    case 2 -> {
                        int level = random.nextInt(16);
                        graph.setSourceLevel(id, level);
                        if (masks.containsKey(id)) {
                            sources.put(id, level);
                        }
                    }
                    case 3 -> {
                        graph.clearSource(id);
                        sources.remove(id);
                    }
                    default -> {
                        boolean source = random.nextInt(8) == 0;
                        graph.addNode(id, ConnectionMask.of(bits), source);
                        masks.put(id, bits);
                        sources.remove(id);
                        if (source) {
                            sources.put(id, 0);
                        }
                    }
                }
                for (int i = 0; i < 1000 && !pipeline.isIdle(); i++) {
                    pipeline.tick();
                }
                assertTrue(pipeline.isIdle(), "it never settles, seed " + seed);
                Map<NodeId, Integer> expected = levels(masks, sources);
                String at = "seed " + seed + ", step " + step;
                String event = "heard, " + at;
                for (NodeId node : masks.keySet()) {
                    assertEquals(expected.get(node), graph.signalLevelAt(node), at);
                    assertEquals(expected.get(node), heard.getOrDefault(node, 0), event);
                }
            }
        }
    }

    private static Map<NodeId, Integer> levels(Map<NodeId, Integer> masks, Map<NodeId, Integer> sources) {
        Map<NodeId, Integer> levels = new HashMap<>();
        masks.keySet().forEach(id -> levels.put(id, sources.getOrDefault(id, 0)));
        for (int round = 0; round < 15; round++) {
            boolean changed = false;
            for (var entry : masks.entrySet()) {
                NodeId id = entry.getKey();
                int offer = levels.get(id) - 1;
                if (offer <= 0) continue;
                for (int d = 0; d < 6; d++) {
                    if ((entry.getValue() >> d & 1) == 0) continue;
                    NodeId next = id.step(d);
                    if ((masks.getOrDefault(next, 0) >> (d ^ 1) & 1) != 0 && !sources.containsKey(next) && levels.get(next) < offer) {
                        levels.put(next, offer);
                        changed = true;
                    }
                }
            }
            if (!changed) break;
        }
        return levels;
    }
}
