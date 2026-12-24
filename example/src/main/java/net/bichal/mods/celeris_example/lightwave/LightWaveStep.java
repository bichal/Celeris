package net.bichal.mods.celeris_example.lightwave;

import net.bichal.mods.celeris.api.simd.VectorOperations;

import java.util.Arrays;

/**
 * Vectorized wave-front step for block-light inside a 16³ section.
 * Comparing every cell of the section with the light that reaches it is one
 * pass over whole arrays, which is what SIMD is good at; following the light from
 * cell to cell is not, and stays with the caller.
 */
public final class LightWaveStep {
    public static final int VOLUME = 16 * 16 * 16;
    private static final float[] ONES = new float[VOLUME];

    static {
        Arrays.fill(ONES, 1.0f);
    }

    private LightWaveStep() {
    }

    /** One step of the wave: the cells that the light in {@code front} brightens, and their new level. Returns how many. */
    public static int step(float[] front, float[] current, boolean[] opaque,
                           float[] outNext, boolean[] outAdvanced) {
        int n = VOLUME;

        System.arraycopy(front, 0, outNext, 0, n);
        VectorOperations.subtractInPlace(outNext, ONES, n);

        boolean[] wouldGain = new boolean[n];
        VectorOperations.greaterThanMask(outNext, current, wouldGain, n);

        int count = 0;
        for (int i = 0; i < n; i++) {
            boolean ok = wouldGain[i] && !opaque[i] && outNext[i] > 0f;
            outAdvanced[i] = ok;
            outNext[i] = ok ? outNext[i] : current[i];
            if (ok) count++;
        }
        return count;
    }
}
