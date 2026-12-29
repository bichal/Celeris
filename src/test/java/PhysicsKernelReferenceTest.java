import net.bichal.mods.celeris.physics.BodyBatch;
import net.bichal.mods.celeris.physics.BodyFlags;
import net.bichal.mods.celeris.physics.BodyParams;
import net.bichal.mods.celeris.physics.CellClass;
import net.bichal.mods.celeris.physics.PhysicsFactory;
import net.bichal.mods.celeris.physics.PhysicsMode;
import net.bichal.mods.celeris.physics.PhysicsTestAccess;
import net.bichal.mods.celeris.physics.TerrainView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Behaviour of the pure-Java reference engine (the specification the native
 * kernel is checked against, and the engine on JVMs without FFM), on
 * hand-built scenes with values worked out from vanilla's
 * ItemEntity/Entity.move arithmetic.
 */
class PhysicsKernelReferenceTest {

    private final PhysicsFactory factory = PhysicsTestAccess.javaFactory();

    @Test
    void freeFallMatchesVanillaArithmetic() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 20.0, 0.5, 0, 0, 0, false, 0);
            double y = 20.0, vy = 0.0;
            for (int tick = 0; tick < 10; tick++) {
                assertEquals(0, b.step(t, 0));
                vy = vy + -0.04;         // applyGravity: getDeltaMovement().add(0, -0.04, 0)
                y = y + vy;              // move: no collision in the air
                vy = vy * 0.98;          // multiply(f, 0.98, f)
                assertEquals(y, b.y(0), "tick " + tick);
                assertEquals(vy, b.vy(0), "tick " + tick);
            }
            assertEquals(0, b.flags(0) & BodyFlags.ON_GROUND);
        }
    }

    @Test
    void landsOnFloorAndRests() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 8.0, 0.5, 0, 0, 0, false, 0);
            for (int tick = 0; tick < 60; tick++) {
                b.step(t, 0);
            }
            assertEquals(5.0, b.y(0), "rests exactly on the floor top");
            assertNotEquals(0, b.flags(0) & BodyFlags.ON_GROUND);
            assertEquals(0.0, b.vx(0));
            assertEquals(0.0, b.vz(0));
        }
    }

    @Test
    void restingItemMovesOnlyEveryFourthTick() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 5.0, 0.5, 0, 0, 0, true, 1);
            int held = 0;
            for (int tick = 0; tick < 8; tick++) {
                b.step(t, 0);
                held += (b.flags(0) & BodyFlags.HELD) != 0 ? 1 : 0;
            }
            assertEquals(6, held, "phase != 0 on 3 of every 4 ticks");
            assertEquals(5.0, b.y(0));
        }
    }

    @Test
    void wallStopsHorizontalMotion() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 5.7, 5.0, 0.5, 0.3, 0, 0, true, 0);
            b.step(t, 0);
            assertEquals(6.0 - 0.125, b.x(0), "box face stops at the wall face x = 6");
            assertEquals(0.0, b.vx(0));
            assertNotEquals(0, b.flags(0) & BodyFlags.H_COLLISION);
        }
    }

    @Test
    void iceIsSlipperier() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 3.5, 5.0, 3.5, 0.2, 0, 0, true, 0);
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 5.0, 10.5, 0.2, 0, 0, true, 0);
            b.step(t, 0);
            assertEquals(0.2 * (double) (0.98F * 0.98F), b.vx(0), "ice: friction 0.98F * 0.98F");
            assertEquals(0.2 * (double) (0.6F * 0.98F), b.vx(1), "stone: friction 0.6F * 0.98F");
        }
    }

    @Test
    void complexCellsAndUnloadedSectionsDefer() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 9.5, 5.0, 9.5, 0, 0, 0, true, 0);   // touches the complex cell
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 100.5, 5.0, 0.5, 0, 0, 0, true, 0); // outside the window
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 4.5, 0.5, 0, 0, 0, true, 0);   // stuck inside the floor
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 5.0, 0.5, 0, 0, 0, true, 0);   // fine
            double y3 = b.y(3);
            assertEquals(3, b.step(t, 0));
            assertEquals(0, b.deferred(0));
            assertEquals(1, b.deferred(1));
            assertEquals(2, b.deferred(2));
            assertEquals(0, b.flags(3) & BodyFlags.DEFERRED);
            assertEquals(y3, b.y(3));
            assertEquals(9.5, b.x(0), "deferred bodies keep their position");
        }
    }

    @Test
    void airborneBodyOverComplexCellDefers() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            // Mid-air, 0.26 above the top of the complex cell at (9, 5, 9): vanilla
            // applies that block's speed factor (getBlockPosBelowThatAffectsMyMovement).
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 9.5, 6.3, 9.5, 0, 0, 0, false, 0);
            // Mid-air over the plain floor: simulated.
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 5.3, 0.5, 0, 0, 0, false, 0);
            assertEquals(1, b.step(t, 0));
            assertEquals(0, b.deferred(0));
            assertEquals(0, b.flags(1) & BodyFlags.DEFERRED);
            assertEquals(5.3 + -0.04, b.y(1));
        }
    }

    @Test
    void itemsLookAlmostAWholeBlockDown() {
        BodyParams entity = new BodyParams(0.04, (double) 0.98F, 0.98, 0.98F, BodyParams.ENTITY_BELOW_OFFSET, false);
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            // 0.66 above the complex cell's top after the move: an item's block below
            // is getOnPos(0.999999F), that cell; any other entity's is getOnPos(0.500001F), air.
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 9.5, 6.7, 9.5, 0, 0, 0, false, 0);
            b.add(entity, 0.25F, 0.25F, 9.5, 6.7, 9.5, 0, 0, 0, false, 0);
            assertEquals(1, b.step(t, 0));
            assertEquals(0, b.deferred(0));
            assertEquals(0, b.flags(1) & BodyFlags.DEFERRED);
            assertEquals(6.7 + -0.04, b.y(1));
        }
    }

    @Test
    void heldBodyOverlappingABlockDefers() {
        try (TerrainView t = PhysicsTestSupport.floorWorld(factory);
             BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            // Resting, on ticks it would not move: vanilla still pushes an item out of a
            // block first (noPhysics -> moveTowardsClosestSpace), which can make it move.
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 0.5, 5.0, 0.5, 0, 0, 0, true, 1);
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 9.5, 5.0, 9.5, 0, 0, 0, true, 1);   // inside the complex cell
            b.add(BodyParams.ITEM, 0.25F, 0.25F, 5.875, 5.0, 0.5, 0, 0, 0, true, 1); // touching the wall face
            assertEquals(1, b.step(t, 0));
            assertNotEquals(0, b.flags(0) & BodyFlags.HELD);
            assertEquals(1, b.deferred(0));
            assertNotEquals(0, b.flags(2) & BodyFlags.HELD);

            t.setCell(0, 5, 0, CellClass.SOLID_DEFAULT); // a block placed where the item rests
            assertEquals(2, b.step(t, 0));
            assertNotEquals(0, b.flags(0) & BodyFlags.DEFERRED);
            assertEquals(0, b.flags(0) & BodyFlags.HELD);
            assertNotEquals(0, b.flags(2) & BodyFlags.HELD);
        }
    }

    @Test
    void removeSwapsLastIntoHole() {
        try (BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            for (int i = 0; i < 5; i++) {
                b.add(BodyParams.ITEM, 0.25F, 0.25F, i, 0, 0, 0, 0, 0, false, 0);
            }
            assertEquals(4, b.remove(1));
            assertEquals(4.0, b.x(1));
            assertEquals(-1, b.remove(3));
            assertEquals(3, b.size());
        }
    }

    @Test
    void broadphaseMatchesBruteForce() {
        try (BodyBatch b = factory.newBatch(2000, PhysicsMode.VANILLA, 100_000)) {
            java.util.SplittableRandom r = new java.util.SplittableRandom(7);
            for (int i = 0; i < 2000; i++) {
                b.add(BodyParams.ITEM, (float) (0.2 + r.nextDouble() * 0.6), (float) (0.2 + r.nextDouble()),
                        r.nextDouble() * 30, r.nextDouble() * 8, r.nextDouble() * 30, 0, 0, 0, false, 0);
            }
            double m = 0.5;
            int pairs = b.broadphase(m);
            double[] hw = new double[b.size()];
            double[] h = new double[b.size()];
            for (int i = 0; i < b.size(); i++) {
                hw[i] = b.halfWidth(i);
                h[i] = b.height(i);
            }
            int brute = 0;
            for (int i = 0; i < b.size(); i++) {
                for (int j = i + 1; j < b.size(); j++) {
                    if (overlap(b, hw, h, i, j, m)) {
                        brute++;
                    }
                }
            }
            assertEquals(brute, pairs);
            for (int k = 0; k < pairs; k++) {
                assertTrue(b.pairA(k) < b.pairB(k));
                assertTrue(overlap(b, hw, h, b.pairA(k), b.pairB(k), m));
            }
        }
    }

    /** Their scaled places round to two cells apart: both kernels missed them. */
    @Test
    void aPairAtTheEdgeOfACellIsFound() {
        for (double x : new double[]{7.0, 1.0, -3000.0}) {
            try (BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 1)) {
                b.add(BodyParams.ITEM, 1.0f, 1.9f, x, -1e-18, x, 0, 0, 0, false, 0);
                b.add(BodyParams.ITEM, 1.0f, 1.9f, x, 1.8999999761581419, x, 0, 0, 0, false, 0);
                assertEquals(1, b.broadphase(0.0), "at " + x);
            }
        }
    }

    /** The second tick only takes the collision away, which its entity has to hear. */
    @Test
    void oneThatStopsPushingAWallSaysSo() {
        try (TerrainView t = factory.newTerrain(1, 1, 1); BodyBatch b = factory.newBatch(16, PhysicsMode.VANILLA, 0)) {
            t.setSection(0, 0, 0, new byte[TerrainView.SECTION_BYTES], 0);
            t.setCell(6, 5, 5, CellClass.SOLID_DEFAULT);
            b.add(new BodyParams(0, 1, 1, 1, 0.5f, false), 0.25f, 0.25f, 5.875, 5, 5.5, 0.25, 0, 0, false, 0);
            assertEquals(0, b.step(t, 0));
            assertEquals(BodyFlags.H_COLLISION | BodyFlags.MOVED, b.flags(0) & (BodyFlags.H_COLLISION | BodyFlags.MOVED));
            assertEquals(0, b.step(t, 0));
            assertEquals(BodyFlags.MOVED, b.flags(0) & (BodyFlags.H_COLLISION | BodyFlags.MOVED));
            assertEquals(0, b.step(t, 0));
            assertEquals(0, b.flags(0) & (BodyFlags.H_COLLISION | BodyFlags.MOVED), "and only once");
        }
    }

    private static boolean overlap(BodyBatch b, double[] hw, double[] h, int i, int j, double m) {
        return b.x(i) - hw[i] - m < b.x(j) + hw[j] && b.x(i) + hw[i] + m > b.x(j) - hw[j]
                && b.y(i) - m < b.y(j) + h[j] && b.y(i) + h[i] + m > b.y(j)
                && b.z(i) - hw[i] - m < b.z(j) + hw[j] && b.z(i) + hw[i] + m > b.z(j) - hw[j];
    }
}
