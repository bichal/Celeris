package net.bichal.mods.celeris.graph.discrete;

/**
 * Hard cap on how many nodes a single {@code propagate()} call may change, so
 * that a pathological network (a redstone clock feeding a huge
 * combinational tree) cannot stall the server tick: those beyond it stay
 * dirty for the next pass, later but not lost.
 */
public record PropagationBudget(int maxNodesPerPass) {

    public PropagationBudget {
        if (maxNodesPerPass < 1) {
            throw new IllegalArgumentException("maxNodesPerPass < 1: " + maxNodesPerPass);
        }
    }

    public static PropagationBudget standard() {
        return new PropagationBudget(4096);
    }
}
