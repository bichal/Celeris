import net.bichal.mods.celeris.core.topology.ConnectionMask;
import net.bichal.mods.celeris.core.topology.NetworkTopology;
import net.bichal.mods.celeris.core.topology.NetworkTopologyImpl;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.util.math.BranchlessTables;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NetworkTopologyTest {

    /** Whatever was added, changed and removed: the neighbors are those that there and here both open to, by direction. */
    @Test
    void theNeighborsThatAreKeptAreThoseThatTheMasksSay() {
        Random random = new Random(11);
        NetworkTopologyImpl topology = new NetworkTopologyImpl();
        Map<NodeId, Integer> masks = new HashMap<>();
        for (int step = 0; step < 20_000; step++) {
            // At the end of the coordinates too, where a step wraps.
            int x = random.nextInt(5) - 2, z = random.nextInt(5);
            NodeId id = NodeId.pack(x < 0 ? NodeId.MAX_XZ + 1 + x : NodeId.MIN_XZ + x, random.nextInt(4), z);
            int mask = random.nextInt(64);
            switch (random.nextInt(3)) {
                case 0 -> {
                    topology.addNode(id, ConnectionMask.of(mask));
                    masks.put(id, mask);
                }
                case 1 -> {
                    topology.updateConnections(id, ConnectionMask.of(mask));
                    masks.put(id, mask);
                }
                default -> {
                    topology.removeNode(id);
                    masks.remove(id);
                }
            }
            if (step % 20 == 0) {
                assertEquals(masks.size(), topology.nodeCount());
                masks.forEach((node, open) -> assertArrayEquals(expected(topology, masks, node, open), actual(topology, node)));
            }
        }
    }

    private static int[] expected(NetworkTopology topology, Map<NodeId, Integer> masks, NodeId node, int open) {
        int[] all = new int[NetworkTopology.MAX_NEIGHBORS];
        int n = 0;
        for (int dir = 0; dir < all.length; dir++) {
            NodeId next = node.step(dir);
            Integer theirs = masks.get(next);
            if ((open & 1 << dir) != 0 && theirs != null && (theirs & 1 << BranchlessTables.opposite(dir)) != 0) {
                all[n++] = topology.denseIndexOf(next);
            }
        }
        return Arrays.copyOf(all, n);
    }

    private static int[] actual(NetworkTopology topology, NodeId node) {
        int[] all = new int[NetworkTopology.MAX_NEIGHBORS];
        int n = topology.neighborDenseIndices(topology.denseIndexOf(node), all);
        return Arrays.copyOf(all, n);
    }
}
