package net.bichal.mods.celeris.pipeline.continuous;

import net.bichal.mods.celeris.api.simd.VectorOperations;
import net.bichal.mods.celeris.graph.segmented.GraphSegment;
import net.bichal.mods.celeris.graph.segmented.SegmentedGraph;

import java.util.Arrays;

/**
 * Default {@link SIMDPipelineSolver}: on each {@link #tick()}, gathers
 * every currently-bound segment's scalar state into a {@link
 * SegmentTickBatch} via the consumer-supplied {@link
 * SegmentTickBatch.Extractor}, advances the whole batch through {@link
 * VectorOperations} in one call, then scatters the results back onto each
 * segment's payload -- one vectorized pass over N segments instead of N
 * scalar payload updates.
 *
 * <p>The actual per-tick transfer model (how flow rate feeds into buffer
 * level) is deliberately the simplest possible additive step here --
 * {@code bufferLevel[i] += flowRate[i]} via {@code
 * VectorOperations#addInPlace}, with {@code
 * VectorOperations#thresholdMask} flagging any segment that overflowed a
 * fixed capacity -- because the real transfer semantics (item queues,
 * fluid units, energy buffers) are consumer-specific and layered on top by
 * whatever supplies the {@link SegmentTickBatch.Extractor}; this class
 * only owns the "batch instead of per-segment" execution strategy.
 */
public final class SIMDPipelineSolverImpl<T> implements SIMDPipelineSolver<T> {

    private static final float DEFAULT_CAPACITY = 1.0f;

    private final SegmentTickBatch batch = new SegmentTickBatch();
    /** {@link #DEFAULT_CAPACITY} in every place: what the levels are compared with. */
    private float[] capacities = new float[0];

    private SegmentedGraph<T> graph;
    private SegmentTickBatch.Extractor<T> extractor;
    @SuppressWarnings("unchecked")
    private GraphSegment<T>[] active = (GraphSegment<T>[]) new GraphSegment[64];

    @Override
    public void bind(SegmentedGraph<T> graph, SegmentTickBatch.Extractor<T> extractor) {
        this.graph = graph;
        this.extractor = extractor;
    }

    @Override
    public void tick() {
        if (graph == null || extractor == null) {
            return;
        }

        int segmentCount = graph.segmentCount();
        if (segmentCount == 0) {
            return;
        }
        if (active.length < segmentCount) {
            active = Arrays.copyOf(active, Integer.highestOneBit(segmentCount - 1) << 1);
        }

        batch.reset();
        for (int i = 0; i < segmentCount; i++) {
            GraphSegment<T> segment = graph.segmentByIndex(i);
            active[i] = segment;
            extractor.gather(segment, batch);
            if (batch.size() != i + 1) {
                throw new IllegalStateException("gather() must add exactly one entry per segment, not " + (batch.size() - i));
            }
        }

        int count = segmentCount;
        float[] flowRates = batch.flowRates();
        float[] bufferLevels = batch.bufferLevels();
        boolean[] overflowMask = batch.overflowMask();

        VectorOperations.addInPlace(bufferLevels, flowRates, count);

        if (capacities.length < count) {
            capacities = new float[bufferLevels.length];
            Arrays.fill(capacities, DEFAULT_CAPACITY);
        }
        VectorOperations.greaterThanMask(bufferLevels, capacities, overflowMask, count);

        for (int i = 0; i < count; i++) {
            extractor.scatter(active[i], i, batch);
            active[i] = null;
        }
    }

    @Override
    public boolean isIdle() {
        return graph == null || graph.segmentCount() == 0;
    }

    @Override
    public String name() {
        return "SIMD continuous";
    }
}
