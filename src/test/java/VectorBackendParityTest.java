import net.bichal.mods.celeris.api.CelerisFeatures;
import net.bichal.mods.celeris.api.simd.VectorOperations;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * What the SIMD and scalar backends promise to agree on: element-wise operations are
 * bit-identical; reductions (dot product, sum) are close but not bit-identical, because
 * the SIMD backend sums per lane. Skipped when the vector module is absent (then both
 * sides would be the scalar backend, which proves nothing).
 */
class VectorBackendParityTest {

    private static float[] randoms(int n, long seed) {
        Random r = new Random(seed);
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            out[i] = (r.nextFloat() - 0.5f) * 8f;
        }
        return out;
    }

    @Test
    void elementWiseOperationsAreBitIdentical() {
        assumeTrue(CelerisFeatures.isSimdActive(), "jdk.incubator.vector not present");
        for (int n : new int[] {1, 3, 7, 8, 16, 33, 64, 1000}) {
            float[] a = randoms(n, n);
            float[] b = randoms(n, n + 1);
            float[] viaApi = a.clone();
            float[] ref = a.clone();
            VectorOperations.addInPlace(viaApi, b, n);
            for (int i = 0; i < n; i++) ref[i] += b[i];
            for (int i = 0; i < n; i++) assertEquals(Float.floatToRawIntBits(ref[i]), Float.floatToRawIntBits(viaApi[i]), "add " + n + "@" + i);

            viaApi = a.clone();
            ref = a.clone();
            VectorOperations.axpyInPlace(viaApi, b, 0.37f, n);
            for (int i = 0; i < n; i++) ref[i] = Math.fma(0.37f, b[i], ref[i]);
            for (int i = 0; i < n; i++) assertEquals(Float.floatToRawIntBits(ref[i]), Float.floatToRawIntBits(viaApi[i]), "axpy " + n + "@" + i);
        }
    }

    @Test
    void reductionsAreCloseToTheSequentialResult() {
        assumeTrue(CelerisFeatures.isSimdActive(), "jdk.incubator.vector not present");
        for (int n : new int[] {1, 3, 7, 8, 16, 33, 64, 1000}) {
            float[] a = randoms(n, 100 + n);
            float[] b = randoms(n, 200 + n);
            double exactDot = 0;
            double exactSum = 0;
            double magnitude = 0;
            for (int i = 0; i < n; i++) {
                exactDot += (double) a[i] * b[i];
                exactSum += a[i];
                magnitude += Math.abs((double) a[i] * b[i]) + Math.abs(a[i]);
            }
            double tolerance = magnitude * n * 1.2e-7;
            assertTrue(Math.abs(VectorOperations.dotProduct(a, b, n) - exactDot) <= tolerance, "dot " + n);
            assertTrue(Math.abs(VectorOperations.sum(a, n) - exactSum) <= tolerance, "sum " + n);
        }
    }

    @Test
    void byteOperationsAgreeOnEveryBackend() {
        int size = 300;
        byte[] data = new byte[size];
        new Random(5).nextBytes(data);
        for (int amount : new int[] {Integer.MIN_VALUE, -1, 0, 1, 100, 254, 255, 256, Integer.MAX_VALUE}) {
            byte[] expected = data.clone();
            for (int i = 0; i < size && amount > 0; i++) {
                expected[i] = (byte) Math.max(0, (data[i] & 0xFF) - (long) amount);
            }
            for (MemoryBackend memory : MemoryBackends.all()) {
                try (memory) {
                    long handle = memory.allocate(size, 8);
                    memory.copyFromHeap(handle, 0, data, 0, size);
                    VectorOperations.saturatingSubtractBytes(memory, handle, 0, size, amount);
                    byte[] result = new byte[size];
                    memory.copyToHeap(handle, 0, result, 0, size);
                    assertArrayEquals(expected, result, memory.name() + ", amount " + amount);
                }
            }
        }
    }

    @Test
    void packedMasksClearThePartialWord() {
        float[] values = randoms(193, 123);
        values[63] = Float.NaN;
        for (int n = 1; n <= values.length; n++) {
            long[] bits = new long[(n + 63) >>> 6];
            java.util.Arrays.fill(bits, -1L);
            VectorOperations.thresholdMaskBits(values, bits, n, -1f);
            for (int i = 0; i < bits.length * 64; i++) {
                assertEquals(i < n && values[i] > -1f, (bits[i >>> 6] & (1L << i)) != 0);
            }
        }
    }

    @Test
    void unalignedFloatCopiesIncludeTheTail() {
        float[] src = randoms(132, 71);
        src[2] = -0.0f;
        for (MemoryBackend memory : MemoryBackends.all()) {
            try (memory) {
                long handle = memory.allocate(600, 8);
                float[] dst = new float[src.length];
                VectorOperations.storeFloats(memory, handle, 3, src, 1, 129);
                VectorOperations.loadFloats(memory, handle, 3, dst, 2, 129);
                assertEquals(0f, dst[1]);
                assertEquals(0f, dst[131]);
                for (int i = 0; i < 129; i++) {
                    assertEquals(src[i + 1], dst[i + 2]);
                    assertEquals(src[i + 1], memory.getFloat(handle, 3 + 4L * i));
                }
                memory.free(handle);
            }
        }
    }
}
