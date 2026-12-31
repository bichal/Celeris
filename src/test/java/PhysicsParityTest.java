import net.bichal.mods.celeris.physics.BodyBatch;
import net.bichal.mods.celeris.physics.BodyParams;
import net.bichal.mods.celeris.physics.CellClass;
import net.bichal.mods.celeris.physics.PhysicsFactory;
import net.bichal.mods.celeris.physics.PhysicsJniTestAccess;
import net.bichal.mods.celeris.physics.PhysicsMode;
import net.bichal.mods.celeris.physics.PhysicsTestAccess;
import net.bichal.mods.celeris.physics.TerrainView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The native kernel, through JNI and through FFM, must produce exactly what the
 * pure-Java reference engine produces, on every ISA this CPU supports: positions, velocities, flags and
 * deferred lists compared bit for bit after every tick. Randomised scenes
 * cover landings, walls, ledges, throttled items, friction classes and
 * deferral; 60 ticks let state (onGround, phase, onGroundNoBlocks) feed back
 * into later ticks.
 */
class PhysicsParityTest {

    private static final int BODIES = 3000;
    private static final int TICKS = 60;
    private static final int[] RULES = {0, PhysicsMode.RULE_SMALL_MOVES};

    private static PhysicsFactory nativeOrSkip() {
        org.junit.jupiter.api.Assumptions.assumeTrue(PhysicsTestAccess.HAS_FFM, "no FFM engine for this Minecraft version");
        try {
            return PhysicsTestAccess.nativeFactory();
        } catch (Throwable t) {
            RequireNative.skipOrFail("celeris_physics not built for this platform (" + t.getMessage()
                    + "); run ./gradlew buildNativeCelerisPhysics");
            return null;
        }
    }

    private static PhysicsFactory jniOrSkip() {
        try {
            return PhysicsJniTestAccess.jniFactory();
        } catch (Throwable t) {
            RequireNative.skipOrFail("celeris_physics not built for this platform (" + t + "); run ./gradlew buildNativeCelerisPhysics");
            return null;
        }
    }

    /** FFM is optional (Java 17 has none, nor Java 21 without --enable-preview): the JNI tests do not depend on it. */
    private static PhysicsFactory ffmOrNull() {
        try {
            return PhysicsTestAccess.nativeFactory();
        } catch (Throwable t) {
            return null;
        }
    }

    @Test
    void jniMatchesReferenceOnEveryIsa() {
        PhysicsFactory jni = jniOrSkip();
        PhysicsFactory ref = PhysicsTestAccess.javaFactory();
        String initial = PhysicsJniTestAccess.forceJniIsa("");
        try {
            for (String isa : PhysicsJniTestAccess.jniIsas()) {
                assertEquals(isa, PhysicsJniTestAccess.forceJniIsa(isa));
                for (PhysicsMode mode : PhysicsMode.values()) {
                    for (int rules : RULES) {
                        assertSameRun(ref, jni, mode, rules, "jni-" + isa);
                    }
                }
            }
        } finally {
            PhysicsJniTestAccess.forceJniIsa(initial);
        }
    }

    @Test
    void jniMatchesFfmOnEveryIsa() {
        PhysicsFactory jni = jniOrSkip();
        PhysicsFactory ffm = ffmOrNull();
        assumeTrue(ffm != null, "FFM not available in this JVM (Java 21 needs --enable-preview)");
        String initial = PhysicsJniTestAccess.forceJniIsa("");
        try {
            for (String isa : PhysicsJniTestAccess.jniIsas()) {
                assertEquals(isa, PhysicsJniTestAccess.forceJniIsa(isa));
                for (PhysicsMode mode : PhysicsMode.values()) {
                    for (int rules : RULES) {
                        assertSameRun(ffm, jni, mode, rules, "jni-" + isa + " vs ffm");
                    }
                }
            }
        } finally {
            PhysicsJniTestAccess.forceJniIsa(initial);
        }
    }

    @Test
    void jniBroadphaseMatchesReferenceOrder() {
        PhysicsFactory jni = jniOrSkip();
        PhysicsFactory ref = PhysicsTestAccess.javaFactory();
        try (BodyBatch a = ref.newBatch(BODIES, PhysicsMode.VANILLA, 50_000);
             BodyBatch b = jni.newBatch(BODIES, PhysicsMode.VANILLA, 50_000)) {
            PhysicsTestSupport.randomBodies(a, BODIES, 3);
            PhysicsTestSupport.randomBodies(b, BODIES, 3);
            for (boolean stop : new boolean[] {true, false}) {
                int na = a.broadphase(0.5, stop);
                assertEquals(na, b.broadphase(0.5, stop));
                assertTrue(na > 0);
                assertSamePairs(a, b, na);
            }
        }
    }

    @Test
    void nativeMatchesReferenceOnEveryIsa() {
        PhysicsFactory nat = nativeOrSkip();
        PhysicsFactory ref = PhysicsTestAccess.javaFactory();
        String initial = PhysicsTestAccess.forceNativeIsa(nat, "");
        try {
            for (String isa : PhysicsTestAccess.nativeIsas(nat)) {
                assertEquals(isa, PhysicsTestAccess.forceNativeIsa(nat, isa));
                for (PhysicsMode mode : PhysicsMode.values()) {
                    for (int rules : RULES) {
                        assertSameRun(ref, nat, mode, rules, "native-" + isa);
                    }
                }
            }
        } finally {
            PhysicsTestAccess.forceNativeIsa(nat, initial);
        }
    }

    @Test
    void nativeBroadphaseMatchesReferenceOrder() {
        PhysicsFactory nat = nativeOrSkip();
        PhysicsFactory ref = PhysicsTestAccess.javaFactory();
        try (BodyBatch a = ref.newBatch(BODIES, PhysicsMode.VANILLA, 50_000);
             BodyBatch b = nat.newBatch(BODIES, PhysicsMode.VANILLA, 50_000)) {
            PhysicsTestSupport.randomBodies(a, BODIES, 3);
            PhysicsTestSupport.randomBodies(b, BODIES, 3);
            int na = a.broadphase(0.5);
            assertEquals(na, b.broadphase(0.5));
            assertTrue(na > 0);
            assertSamePairs(a, b, na);
        }
    }

    private static void assertSamePairs(BodyBatch a, BodyBatch b, int pairs) {
        for (int k = 0; k < Math.min(pairs, a.pairCapacity()); k++) {
            assertEquals(a.pairA(k), b.pairA(k), "pair " + k);
            assertEquals(a.pairB(k), b.pairB(k), "pair " + k);
        }
    }

    private static void assertSameRun(PhysicsFactory ref, PhysicsFactory other, PhysicsMode mode, int rules, String label) {
        try (TerrainView ta = PhysicsTestSupport.randomWorld(ref, 11);
             TerrainView tb = PhysicsTestSupport.randomWorld(other, 11);
             BodyBatch a = ref.newBatch(BODIES, mode, 0);
             BodyBatch b = other.newBatch(BODIES, mode, 0)) {
            PhysicsTestSupport.randomBodies(a, BODIES, 5);
            PhysicsTestSupport.randomBodies(b, BODIES, 5);
            int deferred = 0;
            for (int tick = 0; tick < TICKS; tick++) {
                String at = label + " " + mode + " rules " + rules + " tick " + tick;
                int da = a.step(ta, rules);
                assertEquals(da, b.step(tb, rules), at + ": deferred count");
                for (int k = 0; k < da; k++) {
                    int left = a.deferred(k), right = b.deferred(k);
                    if (left != right) assertEquals(left, right, at + ": deferred[" + k + "]");
                }
                for (int i = 0; i < BODIES; i++) {
                    if (!sameBits(a.x(i), b.x(i)) || !sameBits(a.y(i), b.y(i)) || !sameBits(a.z(i), b.z(i))
                            || !sameBits(a.vx(i), b.vx(i)) || !sameBits(a.vy(i), b.vy(i)) || !sameBits(a.vz(i), b.vz(i))
                            || a.flags(i) != b.flags(i)) {
                        fail(at + ": body " + i + " differs: java (" + a.x(i) + ", " + a.y(i) + ", " + a.z(i) + ") v("
                                + a.vx(i) + ", " + a.vy(i) + ", " + a.vz(i) + ") flags " + Integer.toHexString(a.flags(i))
                                + " vs " + label + " (" + b.x(i) + ", " + b.y(i) + ", " + b.z(i) + ") v("
                                + b.vx(i) + ", " + b.vy(i) + ", " + b.vz(i) + ") flags " + Integer.toHexString(b.flags(i)));
                    }
                }
                deferred += da;
            }
            assertTrue(deferred > 0 && deferred < TICKS * BODIES, "scene exercises both paths");
        }
    }

    private static boolean sameBits(double a, double b) {
        return Double.doubleToRawLongBits(a) == Double.doubleToRawLongBits(b);
    }

    @Test
    void smallJavaBatches() {
        checkSmall(PhysicsTestAccess.javaFactory());
    }

    @Test
    void smallJniBatches() {
        checkSmall(jniOrSkip());
    }

    @Test
    void smallFfmBatches() {
        checkSmall(nativeOrSkip());
    }

    private static void checkSmall(PhysicsFactory factory) {
        try (BodyBatch b = factory.newBatch(128, PhysicsMode.VANILLA, 7);
             TerrainView t = factory.newTerrain(130, 1, 1)) {
            assertThrows(NullPointerException.class, () -> b.add(null, 1, 1, 0, 0, 0, 0, 0, 0, false, 0));
            assertEquals(0, b.size());
            // The original counting sort visited these buckets in this order, including collisions.
            double[] x = {0.5, 0.6, 0.2, 0.7, 0.3, 1.4};
            for (int i = 0; i < x.length; i++) {
                b.add(BodyParams.ITEM, 1, 1, i * 3, 0, 0, 0, 0, 0, false, 0);
            }
            assertEquals(0, b.broadphase(0));
            for (int i = 0; i < x.length; i++) {
                b.setPosition(i, x[i], 0, 0);
            }
            int[] second = {2, 4, 1, 3, 5, 2, 4};
            for (boolean stop : new boolean[] {true, false, true}) {
                assertEquals(stop ? 8 : 13, b.broadphase(0, stop));
                for (int k = 0; k < second.length; k++) {
                    assertEquals(k < 5 ? 0 : 1, b.pairA(k));
                    assertEquals(second[k], b.pairB(k));
                }
            }

            byte[] air = new byte[TerrainView.SECTION_BYTES];
            for (int i = 0; i < 130; i++) {
                t.setSection(i, 0, 0, air, 0);
                t.setCell(i * 16, 0, 0, i);
            }
            for (int i = 0; i < 130; i++) {
                assertEquals(i, t.cell(i * 16, 0, 0));
                t.clearSection(i, 0, 0);
            }
            t.setCell(1, 1, 1, 1);
            assertEquals(CellClass.COMPLEX, t.cell(1, 1, 2));
            t.setOrigin(-1, 0, -1);
            assertEquals(CellClass.COMPLEX, t.cell(1, 1, 1));
            t.setSection(-1, 0, -1, air, 0);
            for (int i = 0; i < b.size(); i++) {
                b.setPosition(i, -4, 5, -4);
                b.setVelocity(i, 0.2, -0.1, -0.3);
            }
            assertEquals(0, b.step(t, 0));
            t.close();
            assertThrows(IllegalStateException.class, () -> b.step(t, 0));
            assertThrows(IllegalStateException.class, () -> t.setCell(0, 0, 0, 0));
        }
    }
}
