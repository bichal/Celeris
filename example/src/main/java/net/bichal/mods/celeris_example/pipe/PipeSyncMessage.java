package net.bichal.mods.celeris_example.pipe;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a client needs besides the item movements themselves
 * ({@code TransitDelta}): the server tick the movements are relative to, which
 * handle is which item, and the shape of every segment (the deltas only name
 * segments by id). Plain data, no Minecraft types.
 *
 * <p>Layout: {@code flags(byte), serverTick(long), then four counted lists}:
 * item definitions {@code (handle, itemId)}, released handles, added segments
 * {@code (id, count, positions...)} and removed segment ids. {@link #read} checks
 * every count against the bytes that remain and returns null for anything
 * malformed, so a bad message is dropped as a whole.
 */
public record PipeSyncMessage(boolean reset, long serverTick,
                       int[] defHandles, int[] defItems, int[] released,
                       long[] segmentIds, long[][] segmentPositions, long[] removedSegments) {

    /** Positions in one segment worth drawing; longer runs are not sent. */
    public static final int MAX_POSITIONS = 8192;
    /** Bytes in one message, and entries in each of its lists: {@link #split} keeps to them. */
    public static final int MAX_BYTES = 1 << 20;
    static final int MAX_ENTRIES = 1 << 16;

    /** The flags, the tick and the four counts. */
    private static final int FIXED_BYTES = 1 + 8 + 4 * 4;
    private static final int DEFINITION_BYTES = 4 + 4;
    private static final int HANDLE_BYTES = 4;
    private static final int SEGMENT_FIXED_BYTES = 8 + 4;
    private static final int POSITION_BYTES = 8;

    public boolean isEmpty() {
        return !reset && defHandles.length == 0 && released.length == 0
                && segmentIds.length == 0 && removedSegments.length == 0;
    }

    /**
     * This in as many messages as its size needs, for {@link #read} to accept each. In order: no list starts before
     * the one ahead of it is through, so a handle is never released before it is defined. The first message has the reset.
     */
    public List<PipeSyncMessage> split() {
        List<PipeSyncMessage> messages = new ArrayList<>();
        int definition = 0;
        int release = 0;
        int segment = 0;
        int removal = 0;
        do {
            int room = MAX_BYTES - FIXED_BYTES;
            int definitionEnd = definition + fitting(defHandles.length - definition, DEFINITION_BYTES, room);
            room -= (definitionEnd - definition) * DEFINITION_BYTES;
            int releaseEnd = release;
            if (definitionEnd == defHandles.length) {
                releaseEnd += fitting(released.length - release, HANDLE_BYTES, room);
                room -= (releaseEnd - release) * HANDLE_BYTES;
            }
            int segmentEnd = segment;
            while (releaseEnd == released.length && segmentEnd < segmentIds.length && segmentEnd - segment < MAX_ENTRIES
                    && segmentBytes(segmentEnd) <= room) {
                room -= segmentBytes(segmentEnd++);
            }
            int removalEnd = removal;
            if (segmentEnd == segmentIds.length) {
                removalEnd += fitting(removedSegments.length - removal, POSITION_BYTES, room);
            }
            messages.add(new PipeSyncMessage(reset && messages.isEmpty(), serverTick,
                    Arrays.copyOfRange(defHandles, definition, definitionEnd), Arrays.copyOfRange(defItems, definition, definitionEnd),
                    Arrays.copyOfRange(released, release, releaseEnd),
                    Arrays.copyOfRange(segmentIds, segment, segmentEnd), Arrays.copyOfRange(segmentPositions, segment, segmentEnd),
                    Arrays.copyOfRange(removedSegments, removal, removalEnd)));
            definition = definitionEnd;
            release = releaseEnd;
            segment = segmentEnd;
            removal = removalEnd;
        } while (definition < defHandles.length || release < released.length || segment < segmentIds.length
                || removal < removedSegments.length);
        return messages;
    }

    private static int fitting(int left, int bytesEach, int room) {
        return Math.min(Math.min(left, MAX_ENTRIES), room / bytesEach);
    }

    private int segmentBytes(int index) {
        return SEGMENT_FIXED_BYTES + segmentPositions[index].length * POSITION_BYTES;
    }

    public byte[] toBytes() {
        int size = FIXED_BYTES;
        size += defHandles.length * DEFINITION_BYTES + released.length * HANDLE_BYTES + removedSegments.length * POSITION_BYTES;
        for (int i = 0; i < segmentPositions.length; i++) {
            size += segmentBytes(i);
        }
        ByteBuffer out = ByteBuffer.allocate(size);
        out.put((byte) (reset ? 1 : 0));
        out.putLong(serverTick);
        out.putInt(defHandles.length);
        for (int i = 0; i < defHandles.length; i++) {
            out.putInt(defHandles[i]);
            out.putInt(defItems[i]);
        }
        out.putInt(released.length);
        for (int handle : released) {
            out.putInt(handle);
        }
        out.putInt(segmentIds.length);
        for (int i = 0; i < segmentIds.length; i++) {
            out.putLong(segmentIds[i]);
            out.putInt(segmentPositions[i].length);
            for (long position : segmentPositions[i]) {
                out.putLong(position);
            }
        }
        out.putInt(removedSegments.length);
        for (long id : removedSegments) {
            out.putLong(id);
        }
        return out.array();
    }

    public static PipeSyncMessage read(byte[] data) {
        if (data == null || data.length > MAX_BYTES) {
            return null;
        }
        try {
            ByteBuffer in = ByteBuffer.wrap(data);
            boolean reset = in.get() != 0;
            long tick = in.getLong();

            int n = count(in, DEFINITION_BYTES);
            int[] defHandles = new int[n];
            int[] defItems = new int[n];
            for (int i = 0; i < n; i++) {
                defHandles[i] = in.getInt();
                defItems[i] = in.getInt();
            }
            n = count(in, HANDLE_BYTES);
            int[] released = new int[n];
            for (int i = 0; i < n; i++) {
                released[i] = in.getInt();
            }
            n = count(in, SEGMENT_FIXED_BYTES);
            long[] ids = new long[n];
            long[][] positions = new long[n][];
            for (int i = 0; i < n; i++) {
                ids[i] = in.getLong();
                int len = in.getInt();
                if (len < 1 || len > MAX_POSITIONS || len > in.remaining() / POSITION_BYTES) {
                    return null;
                }
                positions[i] = new long[len];
                for (int j = 0; j < len; j++) {
                    positions[i][j] = in.getLong();
                }
            }
            n = count(in, POSITION_BYTES);
            long[] removed = new long[n];
            for (int i = 0; i < n; i++) {
                removed[i] = in.getLong();
            }
            if (in.hasRemaining()) {
                return null;
            }
            return new PipeSyncMessage(reset, tick, defHandles, defItems, released, ids, positions, removed);
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            return null;
        }
    }

    private static int count(ByteBuffer in, int bytesPerEntry) {
        int n = in.getInt();
        if (n < 0 || n > MAX_ENTRIES || (long) n * bytesPerEntry > in.remaining()) {
            throw new IllegalArgumentException("bad count");
        }
        return n;
    }
}
