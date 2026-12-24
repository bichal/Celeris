import net.bichal.mods.celeris_example.pipe.PipeSyncMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

class PipeSyncMessageTest {

    private static PipeSyncMessage sample() {
        return new PipeSyncMessage(true, 12345L,
                new int[]{0, 7}, new int[]{3, 99}, new int[]{4},
                new long[]{10L, 11L}, new long[][]{{1L, 2L, 3L}, {-1L, 5L}}, new long[]{9L});
    }

    @Test
    void roundTripKeepsEverything() {
        PipeSyncMessage read = PipeSyncMessage.read(sample().toBytes());
        assertNotNull(read);
        assertTrue(read.reset());
        assertEquals(12345L, read.serverTick());
        assertArrayEquals(new int[]{0, 7}, read.defHandles());
        assertArrayEquals(new int[]{3, 99}, read.defItems());
        assertArrayEquals(new int[]{4}, read.released());
        assertArrayEquals(new long[]{10L, 11L}, read.segmentIds());
        assertArrayEquals(new long[]{-1L, 5L}, read.segmentPositions()[1]);
        assertArrayEquals(new long[]{9L}, read.removedSegments());
    }

    @Test
    void malformedMessagesAreRejected() {
        byte[] good = sample().toBytes();
        assertNull(PipeSyncMessage.read(null));
        assertNull(PipeSyncMessage.read(new byte[0]));
        for (int cut = 0; cut < good.length; cut++) {
            assertNull(PipeSyncMessage.read(Arrays.copyOf(good, cut)), "truncated at " + cut);
        }
        byte[] trailing = Arrays.copyOf(good, good.length + 1);
        assertNull(PipeSyncMessage.read(trailing));
        byte[] hugeCount = good.clone();
        hugeCount[9] = 0x7F; // first list count: far more entries than bytes
        assertNull(PipeSyncMessage.read(hugeCount));
        assertNull(PipeSyncMessage.read(new byte[PipeSyncMessage.MAX_BYTES + 1]));
    }

    @Test
    void whatIsTooLongForOneMessageArrivesInSeveral() {
        int[] handles = IntStream.range(0, 150_000).toArray();
        int[] items = Arrays.stream(handles).map(h -> h * 3).toArray();
        int[] released = IntStream.range(0, 70_000).toArray();
        long[] ids = LongStream.range(0, 70_000).toArray();
        long[][] shapes = new long[ids.length][];
        for (int i = 0; i < shapes.length; i++) {
            shapes[i] = new long[i == 123 ? PipeSyncMessage.MAX_POSITIONS : 2];
            shapes[i][1] = i;
        }
        long[] removed = LongStream.range(0, 200_000).toArray();

        List<Integer> readHandles = new ArrayList<>();
        List<Integer> readItems = new ArrayList<>();
        List<Integer> readReleased = new ArrayList<>();
        List<Long> readIds = new ArrayList<>();
        List<Long> readRemoved = new ArrayList<>();
        int messages = 0;
        for (PipeSyncMessage part : new PipeSyncMessage(true, 5L, handles, items, released, ids, shapes, removed).split()) {
            PipeSyncMessage read = PipeSyncMessage.read(part.toBytes());
            assertNotNull(read, "message " + messages);
            assertEquals(messages == 0, read.reset());
            assertEquals(5L, read.serverTick());
            if (read.released().length > 0) {
                assertEquals(handles.length, readHandles.size() + read.defHandles().length, "nothing is released before it is defined");
            }
            Arrays.stream(read.defHandles()).forEach(readHandles::add);
            Arrays.stream(read.defItems()).forEach(readItems::add);
            Arrays.stream(read.released()).forEach(readReleased::add);
            for (int i = 0; i < read.segmentIds().length; i++) {
                assertArrayEquals(shapes[(int) read.segmentIds()[i]], read.segmentPositions()[i]);
                readIds.add(read.segmentIds()[i]);
            }
            Arrays.stream(read.removedSegments()).forEach(readRemoved::add);
            messages++;
        }
        assertArrayEquals(handles, readHandles.stream().mapToInt(i -> i).toArray());
        assertArrayEquals(items, readItems.stream().mapToInt(i -> i).toArray());
        assertArrayEquals(released, readReleased.stream().mapToInt(i -> i).toArray());
        assertArrayEquals(ids, readIds.stream().mapToLong(i -> i).toArray());
        assertArrayEquals(removed, readRemoved.stream().mapToLong(i -> i).toArray());
        assertEquals(1, sample().split().size());
        assertArrayEquals(sample().toBytes(), sample().split().getFirst().toBytes());
    }

    @Test
    void emptyMessageIsEmptyUnlessItResets() {
        PipeSyncMessage none = new PipeSyncMessage(false, 1L, new int[0], new int[0], new int[0],
                new long[0], new long[0][], new long[0]);
        assertTrue(none.isEmpty());
        assertFalse(sample().isEmpty());
        assertNotNull(PipeSyncMessage.read(none.toBytes()));
    }
}
