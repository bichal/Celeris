package net.bichal.mods.celeris.graph.discrete;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.bichal.mods.celeris.core.dirty.DirtyQueue;
import net.bichal.mods.celeris.core.topology.NetworkTopology;

import java.util.Arrays;

/**
 * Brings the levels of a {@link DiscreteGraph} up to date after a change: each node that is not a source has the
 * level of its strongest neighbor, less one. Only the nodes whose level changes and those next to them are looked
 * at, however big the network is, and a network where nothing changed costs one look at the queue.
 *
 * <p>As the game's own light does it: first, what no longer has a stronger neighbor to live off goes dark, from where
 * the change was and outward; then what is left of the light comes back in, from the strongest level to the
 * weakest, so that each node is given its level once. Two nodes that feed each other do not count each other down
 * to nothing one step at a time, and listeners hear of a node once a pass, with the level it had and the one it has.
 *
 * <p>A pass changes {@link PropagationBudget#maxNodesPerPass} nodes at most. Those it has no room for are left
 * dirty for the next.
 */
public final class SignalSolver {

    private static final int LEVELS = 16;
    private static final int NONE = -1;

    private final NetworkTopology topology;
    private final DiscreteNodeStore nodes;
    private final DirtyQueue dirtyQueue;

    // All reused from pass to pass: nothing is allocated once they have grown.
    private final int[] seeds;
    private final int[] touched;
    private final byte[] levelBefore;   // of touched, slot by slot
    private final byte[] levelAfter;
    /** While the listener hears of the pass. */
    private boolean reporting;
    private int touchedCount;
    private int[] slotOf = new int[0];  // dense index -> place in touched, or NONE
    private final IntArrayList dark = new IntArrayList();
    private final IntArrayList[] rising = new IntArrayList[LEVELS];
    private final int[] near = new int[NetworkTopology.MAX_NEIGHBORS];
    private final int[] around = new int[NetworkTopology.MAX_NEIGHBORS];

    private DiscreteGraphImpl.LevelChangeSink levelChangeSink;

    public SignalSolver(NetworkTopology topology, DiscreteNodeStore nodes, DirtyQueue dirtyQueue, PropagationBudget budget) {
        this.topology = topology;
        this.nodes = nodes;
        this.dirtyQueue = dirtyQueue;
        this.seeds = new int[budget.maxNodesPerPass()];
        this.touched = new int[budget.maxNodesPerPass()];
        this.levelBefore = new byte[budget.maxNodesPerPass()];
        this.levelAfter = new byte[budget.maxNodesPerPass()];
        for (int i = 0; i < LEVELS; i++) {
            rising[i] = new IntArrayList();
        }
    }

    void setLevelChangeSink(DiscreteGraphImpl.LevelChangeSink sink) {
        this.levelChangeSink = sink;
    }

    /**
     * One pass over what is dirty. Returns how many nodes have another level than before it. From within a listener it does nothing:
     * what that changes waits for the next pass.
     */
    public int propagate() {
        if (reporting || dirtyQueue.isIdle()) {
            return 0;
        }
        growSlots();
        touchedCount = 0;
        int seedCount = 0;
        for (int seed; seedCount < seeds.length && (seed = dirtyQueue.poll()) >= 0; ) {
            if (seed < slotOf.length) { // else its node was removed, and with it all that it could have lit
                seeds[seedCount++] = seed;
            }
        }
        for (int i = 0; i < seedCount; i++) {
            darkenIfUnfed(seeds[i]);
        }
        // Grows while it is walked.
        for (int i = 0; i < dark.size(); i++) {
            int n = topology.neighborDenseIndices(dark.getInt(i), near);
            for (int k = 0; k < n; k++) {
                darkenIfUnfed(near[k]);
            }
        }
        dark.clear();

        for (int i = 0, n = touchedCount; i < n; i++) {
            rise(touched[i], incoming(touched[i]));
        }
        for (int i = 0; i < seedCount; i++) {
            if (!nodes.isSource(seeds[i])) {
                rise(seeds[i], incoming(seeds[i]));
            }
        }
        for (int level = LEVELS - 1; level > 0; level--) {
            IntArrayList here = rising[level];
            for (int i = 0; i < here.size(); i++) {
                light(here.getInt(i), level);
            }
            here.clear();
        }
        return report();
    }

    /** Puts out a node that has more light than comes in from its neighbors. */
    private void darkenIfUnfed(int node) {
        int state = nodes.packedState(node);
        int level = DiscreteNodeStore.signalBits(state);
        if (level == 0 || DiscreteNodeStore.isSourceBits(state) || incoming(node) >= level || !touch(node, level)) {
            return;
        }
        nodes.setSignalLevel(node, 0);
        dark.add(node);
    }

    private void light(int node, int level) {
        int before = nodes.signalLevel(node);
        if (before >= level || !touch(node, before)) {
            return;
        }
        nodes.setSignalLevel(node, level);
        int n = topology.neighborDenseIndices(node, near);
        for (int k = 0; k < n; k++) {
            if (!nodes.isSource(near[k])) {
                rise(near[k], level - 1);
            }
        }
    }

    private void rise(int node, int level) {
        if (level > nodes.signalLevel(node)) {
            rising[level].add(node);
        }
    }

    private int incoming(int node) {
        int strongest = 0;
        int n = topology.neighborDenseIndices(node, around);
        for (int k = 0; k < n; k++) {
            strongest = Math.max(strongest, nodes.signalLevel(around[k]));
        }
        return Math.max(strongest - 1, 0);
    }

    /** Remembers the level a node had before this pass. False, with the node left for the next, if there is no room for another. */
    private boolean touch(int node, int level) {
        if (slotOf[node] != NONE) {
            return true;
        }
        if (touchedCount == touched.length) {
            dirtyQueue.markDirty(node);
            return false;
        }
        slotOf[node] = touchedCount;
        levelBefore[touchedCount] = (byte) level;
        touched[touchedCount++] = node;
        return true;
    }

    private int report() {
        int changed = 0;
        for (int i = 0; i < touchedCount; i++) {
            int node = touched[i], before = levelBefore[i], after = nodes.signalLevel(node);
            slotOf[node] = NONE;
            if (before != after) { // kept until all are known: a listener may change the levels of others
                touched[changed] = node;
                levelBefore[changed] = (byte) before;
                levelAfter[changed++] = (byte) after;
            }
        }
        if (levelChangeSink != null) {
            reporting = true;
            try {
                for (int i = 0; i < changed; i++) {
                    levelChangeSink.onChanged(touched[i], levelBefore[i], levelAfter[i]);
                }
            } finally {
                reporting = false;
            }
        }
        return changed;
    }

    private void growSlots() {
        int need = topology.denseCapacity(), had = slotOf.length;
        if (need > had) {
            slotOf = Arrays.copyOf(slotOf, Math.max(64, Integer.highestOneBit(need - 1) << 1));
            Arrays.fill(slotOf, had, slotOf.length, NONE);
        }
    }
}
