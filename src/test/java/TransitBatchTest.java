import net.bichal.mods.celeris.api.transit.ClientItemTable;
import net.bichal.mods.celeris.api.transit.TransitDelta;
import net.bichal.mods.celeris.core.topology.NetworkTopologyImpl;
import net.bichal.mods.celeris.core.topology.NodeId;
import net.bichal.mods.celeris.graph.segmented.SegmentedGraphImpl;
import net.bichal.mods.celeris.pipeline.transit.*;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class TransitBatchTest {
    private static SegmentedGraphImpl<TransitPayload> pipe() {
        var graph = new SegmentedGraphImpl<>(new NetworkTopologyImpl(), TransitPayload::new);
        graph.addNodes(new long[]{0, NodeId.packRaw(1, 0, 0)}, new int[]{32, 16}, 2);
        return graph;
    }

    @Test
    void slidingQueueMatchesPackedAdvanceAndRoundTrips() {
        var a = pipe();
        var b = pipe();
        var endpoints = new TransitEndpoints() {
            public int terminalMask(long node) {
                return 1;
            }

            public boolean deliver(long node, int direction, int handle) {
                return true;
            }
        };
        var config = new TransitConfig(1f / 256, 1f / 128);
        var left = new TransitSolver(config, new RoundRobinRouter(), endpoints);
        var right = new TransitSolver(config, new RoundRobinRouter(), endpoints, null, (p, s, n) -> {
            for (int i = 0; i < n; i++) p[i] += s[i];
        });
        left.bind(a);
        right.bind(b);
        TransitQueue q = a.segmentByIndex(0).payload().forward();
        TransitQueue ref = b.segmentByIndex(0).payload().forward();
        for (int i = 0; i < 1400; i++) {
            assertTrue(left.insert(new NodeId(0), 5, i));
            assertTrue(right.insert(new NodeId(0), 5, i));
            left.tick();
            right.tick();
            assertEquals(Math.min(i + 1, 127), q.size());
            for (int j = 0; j < q.size(); j++) {
                assertEquals(i + 1 - q.size() + j, q.handleAt(j));
                assertEquals(ref.progressAt(j), q.progressAt(j));
            }
        }
        var codec = new TransitStateCodec();
        var bytes = ByteBuffer.allocate(codec.maxSize(a.segmentByIndex(0)));
        codec.write(a.segmentByIndex(0), bytes);
        codec.read(b.segmentByIndex(0), 1, false, bytes.flip());
        assertEquals(q.handleAt(0), ref.handleAt(0));
        assertEquals(q.handleAt(126), ref.handleAt(126));
    }

    @Test
    void stableStateAndMigrationOrderMatchesAList() {
        var codec = new TransitStateCodec();
        var random = new Random(718);
        var src = pipe().segmentByIndex(0);
        var dst = pipe().segmentByIndex(0);
        var expected = new ArrayList<Integer>();
        float[] positions = new float[4096];
        for (var segment : List.of(dst, src)) {
            var buf = ByteBuffer.allocateDirect(8 + 12 * 2048).order(ByteOrder.LITTLE_ENDIAN);
            buf.putInt(0).putInt(2048);
            for (int j = 0; j < 2048; j++) {
                int handle = expected.size();
                expected.add(handle);
                positions[handle] = random.nextInt(33) / 32f;
                buf.putFloat(positions[handle]).putFloat(handle + 1).putInt(handle);
            }
            codec.read(segment, 1, true, buf.flip());
        }
        expected.sort(Comparator.comparingDouble(h -> -positions[h]));
        var events = new ArrayList<Integer>();
        var migrator = new TransitMigrator((h, s, p) -> fail());
        migrator.setEvents(new TransitEvents() {
            @Override
            public void itemEntered(long id, boolean forward, int handle, float speed, float progress, long tick) {
                events.add(handle);
            }
        }, () -> 1L);
        migrator.migrate(List.of(src), List.of(dst));
        assertEquals(expected, events);
        TransitQueue q = dst.payload().forward();
        for (int i = 0; i < q.size(); i++) {
            int handle = expected.get(i);
            assertEquals(handle, q.handleAt(i));
            assertEquals(handle + 1f, q.speedAt(i));
            assertEquals(positions[handle], q.progressAt(i));
        }
        var corrupt = ByteBuffer.allocate(20).putInt(0).putInt(1).putFloat(0).putFloat(Float.NaN).putInt(1);
        assertThrows(IllegalArgumentException.class, () -> codec.read(dst, 1, false, corrupt.flip()));
        assertEquals(expected.size(), q.size());
    }

    @Test
    void maximumWidthMovesCrossWriterGrowthBoundaries() {
        var writer = new TransitDelta.Writer();
        for (int i = 0; i < TransitDelta.MAX_OPS; i++) {
            assertTrue(writer.move(Integer.MAX_VALUE - i, Long.MAX_VALUE, true, -0f, 64f, 65535));
        }
        byte[] data = writer.toBytes();
        assertEquals(11 + 26 * TransitDelta.MAX_OPS, data.length);
        var table = new ClientItemTable();
        for (int n = data.length - 26; n < data.length; n++) {
            assertFalse(table.apply(data, n));
            assertEquals(0, table.size());
        }
        assertTrue(table.apply(data, data.length));
        assertEquals(TransitDelta.MAX_OPS, table.size());
        assertEquals(Long.MAX_VALUE, table.segmentAt(0));
        assertEquals(-0f, table.startProgressAt(0));
        assertEquals(64f, table.speedAt(0));
    }
}
