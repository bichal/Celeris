package net.bichal.mods.celeris.pipeline.transit;

import it.unimi.dsi.fastutil.Arrays;

/**
 * Items travelling one way along a segment, in struct-of-arrays form: three
 * parallel primitive arrays (progress, speed, handle) and no object per item.
 * {@code handle} is an index into whatever registry the consumer keeps (stack,
 * filter id, ...); Celeris never looks inside it.
 *
 * <p>{@code progress} is the distance travelled from the entry end, in blocks
 * (0 = just entered, {@code segment.length()} = at the exit node). Index 0 is
 * the head (largest progress), the last index the tail, so a queue is always
 * sorted by progress, descending. Speed is blocks per tick.
 *
 * <p>Not thread-safe; owned by the graph's thread. The solver mutates it every
 * tick: read it between ticks.
 */
public final class TransitQueue {

    private static final float[] EMPTY = new float[0];
    private static final int[] NO_HANDLES = new int[0];
    float[] progress = EMPTY;
    float[] speed = EMPTY;
    int[] handle = NO_HANDLES;
    int head;
    int size;

    /** Distance the head went past the exit in the last tick (used to carry motion across a junction). */
    float carry;
    /** True while the head waits at the exit because nothing downstream accepted it. */
    boolean blocked;
    /**
     * True when the last tick found every item pressed against the one ahead and the head against the
     * exit: another tick would change nothing but {@link #carry}, so the solver skips the pass over the items.
     * Cleared by every change to the queue.
     */
    boolean settled;
    /** True once an item with a speed that is negative or not a number was added: such a queue is never settled. */
    boolean oddSpeed;

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public float progressAt(int index) {
        checkIndex(index);
        return progress[head + index];
    }

    public float speedAt(int index) {
        checkIndex(index);
        return speed[head + index];
    }

    public int handleAt(int index) {
        checkIndex(index);
        return handle[head + index];
    }

    /** True while the head item sits at the exit node, waiting to be accepted. */
    public boolean isBlocked() {
        return blocked;
    }

    public void setSpeedAt(int index, float newSpeed) {
        checkIndex(index);
        speed[head + index] = newSpeed;
        settled = false;
        oddSpeed |= !(newSpeed >= 0f);
    }

    /** Also used to gather a batch before sorting it. */
    void addTail(int itemHandle, float itemSpeed, float newProgress) {
        if (head + size == progress.length) {
            makeRoom();
        }
        settled = false;
        oddSpeed |= !(itemSpeed >= 0f);
        int at = head + size++;
        progress[at] = newProgress;
        speed[at] = itemSpeed;
        handle[at] = itemHandle;
    }

    /** Keep equal arrivals in input order. As with insertion, nothing crosses a NaN. */
    void sortByProgress() {
        int start = head;
        for (int i = head; i < head + size; i++) {
            if (Float.isNaN(progress[i])) {
                start = i + 1;
            } else if (i > start && progress[i] > progress[i - 1]) {
                while (i + 1 < head + size && !Float.isNaN(progress[i + 1])) {
                    i++;
                }
                Arrays.mergeSort(start, i + 1,
                        (a, b) -> progress[a] == progress[b] ? 0 : Float.compare(progress[b], progress[a]),
                        this::swap);
            }
        }
    }

    private void swap(int a, int b) {
        float p = progress[a], s = speed[a];
        int h = handle[a];
        progress[a] = progress[b];
        speed[a] = speed[b];
        handle[a] = handle[b];
        progress[b] = p;
        speed[b] = s;
        handle[b] = h;
    }

    void removeHead() {
        head = --size == 0 ? 0 : head + 1;
        blocked = false;
        settled = false;
        oddSpeed &= size > 0;
        carry = 0f;
    }

    void clear() {
        head = size = 0;
        blocked = false;
        settled = false;
        oddSpeed = false;
        carry = 0f;
    }

    // Leave room for many appends between copies, even when removing and adding in lockstep.
    private void makeRoom() {
        if (head < (size + 1) / 2 || size == 0) {
            int capacity = Math.max(4, progress.length << 1);
            progress = java.util.Arrays.copyOfRange(progress, head, head + capacity);
            speed = java.util.Arrays.copyOfRange(speed, head, head + capacity);
            handle = java.util.Arrays.copyOfRange(handle, head, head + capacity);
            head = 0;
        } else {
            compact();
        }
    }

    void compact() {
        System.arraycopy(progress, head, progress, 0, size);
        System.arraycopy(speed, head, speed, 0, size);
        System.arraycopy(handle, head, handle, 0, size);
        head = 0;
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException(index);
        }
    }
}
