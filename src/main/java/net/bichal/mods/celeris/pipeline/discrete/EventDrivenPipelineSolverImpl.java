package net.bichal.mods.celeris.pipeline.discrete;

import net.bichal.mods.celeris.core.dirty.DirtyQueue;
import net.bichal.mods.celeris.graph.discrete.SignalSolver;

/**
 * Default {@link EventDrivenPipelineSolver}: runs {@link SignalSolver} passes until nothing is dirty. One is enough
 * unless more nodes changed than a pass has room for, or a listener changed the graph while it was told of a
 * change. {@link #MAX_PASSES_PER_TICK} is for a circuit whose listeners never let it settle: it flips
 * that many times a tick at most, and goes on in the next.
 */
public final class EventDrivenPipelineSolverImpl implements EventDrivenPipelineSolver {

    private static final int MAX_PASSES_PER_TICK = 64;

    private final SignalSolver solver;
    private final DirtyQueue dirtyQueue;

    public EventDrivenPipelineSolverImpl(SignalSolver solver, DirtyQueue dirtyQueue) {
        this.solver = solver;
        this.dirtyQueue = dirtyQueue;
    }

    @Override
    public void tick() {
        for (int pass = 0; pass < MAX_PASSES_PER_TICK && !dirtyQueue.isIdle(); pass++) {
            solver.propagate();
        }
    }

    @Override
    public boolean isIdle() {
        return dirtyQueue.isIdle();
    }

    @Override
    public String name() {
        return "event-driven discrete";
    }
}
