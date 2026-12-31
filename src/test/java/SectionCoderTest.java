import net.bichal.mods.celeris.core.memory.SectionCoder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Sections come back as they were, damaged ones are refused or come back as others, and wrong arguments never reach native code. */
class SectionCoderTest {

    private static final int LAYER = SectionCoder.LAYER, SECTION = SectionCoder.SECTION;
    private final char[] palette = {7, 500, 3, 59_999, 12};
    private final int[] counts = new int[5];

    @BeforeEach
    void needsTheLibrary() {
        RequireNative.assumeOrFail(SectionCoder.isAvailable(), "no bundled libzstd for this platform");
    }

    private static char[] places(Random random, int noise) {
        char[] world = new char[LAYER + SECTION];
        for (int i = 0; i < SECTION; i++) {
            world[LAYER + i] = (char) (random.nextInt(noise) == 0 ? random.nextInt(5) : i >> 10);
        }
        return world;
    }

    @Test
    void blocksAndLightComeBack() {
        Random random = new Random(1);
        try (SectionCoder there = SectionCoder.create(); SectionCoder here = SectionCoder.create()) {
            for (int bits = 4; bits <= 8; bits++) {
                char[] places = places(random, 9), world = places.clone(), back = new char[world.length];
                byte[] light = new byte[SectionCoder.LIGHT], lit = new byte[light.length];
                random.nextBytes(light);
                there.start();
                assertTrue(there.flag(true, bits, true));
                assertEquals(4321, there.number(true, 13, 4321));
                long hash = there.takeBlocks(world, LAYER, palette, 5, counts);
                assertNotEquals(0, hash);
                there.writeBlocks(palette, 5);
                there.ground();
                long lights = there.takeLight(light, 0);
                assertNotEquals(0, lights);
                there.writeLight(true, world, LAYER);
                assertEquals(lights, there.takeLight(light, 0));
                there.writeLight(false, world, -1);
                byte[] coded = there.finish(3);

                here.open(coded, 3, coded.length - 3);
                assertTrue(here.flag(false, bits, false));
                assertEquals(4321, here.number(false, 13, 0));
                int[] again = new int[5];
                int each = 64 / bits;
                byte[] packed = new byte[(SECTION + each - 1) / each * 8];
                assertTrue(here.readBlocks(back, LAYER, palette, 5, again, bits, packed, 0));
                assertArrayEquals(world, back);
                assertArrayEquals(counts, again);
                for (int i = 0; i < SECTION; i++) {
                    assertEquals(palette[places[LAYER + i]], world[LAYER + i]);
                    long word = java.nio.ByteBuffer.wrap(packed).getLong(i / each * 8);
                    assertEquals(places[LAYER + i], word >>> i % each * bits & (1 << bits) - 1);
                }
                char[] unpacked = new char[world.length];
                assertTrue(SectionCoder.unpack(packed, 0, bits, 5, unpacked, LAYER));
                assertArrayEquals(places, unpacked);
                assertFalse(SectionCoder.unpack(packed, 0, bits, 3, unpacked, LAYER), "places out of the palette");
                if (64 % bits != 0) {
                    packed[80] |= (byte) 0x80;
                    assertFalse(SectionCoder.unpack(packed, 0, bits, 5, unpacked, LAYER), "something in between");
                }
                here.ground();
                here.readLight(true, back, LAYER, lit, 0);
                assertArrayEquals(light, lit);
                here.readLight(false, back, -1, lit, 0);
                assertArrayEquals(light, lit);
            }
        }
    }

    /** The hash is that of the blocks, whatever the order of the palette, and of light that is not the same everywhere. */
    @Test
    void theSameIsTakenForTheSame() {
        Random random = new Random(3);
        try (SectionCoder coder = SectionCoder.create()) {
            coder.start();
            char[] places = places(random, 9), other = places.clone(), turned = {12, 59_999, 3, 500, 7};
            for (int i = LAYER; i < other.length; i++) {
                other[i] = (char) (4 - other[i]);
            }
            char[] changed = places.clone();
            changed[LAYER + 100] = (char) ((changed[LAYER + 100] + 1) % 5);
            long hash = coder.takeBlocks(places, LAYER, palette, 5, counts);
            assertEquals(hash, coder.takeBlocks(other, LAYER, turned, 5, counts));
            assertNotEquals(hash, coder.takeBlocks(changed, LAYER, palette, 5, counts));
            byte[] light = new byte[SectionCoder.LIGHT];
            assertEquals(0, coder.takeLight(light, 0));
            light[2000] = 1;
            assertNotEquals(0, coder.takeLight(light, 0));
        }
    }

    @Test
    void damageIsHarmless() {
        Random random = new Random(2);
        try (SectionCoder there = SectionCoder.create()) {
            there.start();
            there.takeBlocks(places(random, 5), LAYER, palette, 5, counts);
            there.writeBlocks(palette, 5);
            byte[] good = there.finish(0);
            for (int round = 0; round < 200; round++) {
                byte[] bad = good.clone();
                bad[random.nextInt(bad.length)] ^= (byte) (1 + random.nextInt(255));
                try (SectionCoder here = SectionCoder.create()) {
                    here.open(bad, 0, random.nextInt(bad.length + 1));
                    here.readBlocks(new char[LAYER + SECTION], LAYER, palette, 1 + random.nextInt(5), new int[5], 4, new byte[SECTION / 2], 0);
                }
            }
        }
    }

    @Test
    void wrongArgumentsAreRefused() {
        SectionCoder coder = SectionCoder.create();
        char[] world = new char[LAYER + SECTION];
        byte[] light = new byte[SectionCoder.LIGHT];
        coder.start();
        assertThrows(IndexOutOfBoundsException.class, () -> coder.flag(true, 16, true));
        assertThrows(IllegalArgumentException.class, () -> coder.number(true, 32, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.takeBlocks(world, LAYER + 1, palette, 5, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.takeBlocks(world, 0, palette, 5, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.takeBlocks(world, LAYER, palette, 6, counts));
        assertThrows(IllegalArgumentException.class, () -> coder.takeBlocks(world, LAYER, palette, 0, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.takeLight(light, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> SectionCoder.unpack(light, 1, 4, 5, world, LAYER));
        assertThrows(IndexOutOfBoundsException.class, () -> SectionCoder.unpack(light, 0, 4, 5, world, LAYER + 1));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.open(light, 1, light.length));
        assertThrows(IllegalArgumentException.class, () -> coder.readBlocks(world, LAYER, palette, 5, counts, 9, new byte[SECTION * 2], 0));
        assertThrows(IllegalArgumentException.class, () -> coder.readBlocks(world, LAYER, new char[17], 17, new int[17], 4, new byte[SECTION], 0));
        world[LAYER + 5] = 5; // not in the palette
        assertThrows(IllegalArgumentException.class, () -> coder.takeBlocks(world, LAYER, palette, 5, counts));
        coder.close();
        coder.close();
        assertThrows(IllegalStateException.class, coder::start);
        assertThrows(IllegalStateException.class, () -> coder.finish(0));
    }

    @Test
    void matchesEarlierStreamsAcrossPaletteSizes() {
        Random random = new Random(43);
        char[] world = new char[LAYER + SECTION], kinds = new char[256];
        byte[] light = new byte[SectionCoder.LIGHT];
        int[] counts = new int[256];
        for (int i = 0; i < kinds.length; i++) {
            kinds[i] = (char) (50000 - i);
        }
        // Recorded with the original coder, keeping the same model between chunks.
        try (SectionCoder coder = SectionCoder.create()) {
            for (int hash : new int[]{581258639, -623791743, -844069038}) {
                coder.start();
                coder.ground();
                for (int j = 0; j < 24; j++) {
                    int size = 1 << (4 + j % 5);
                    for (int i = LAYER; i < world.length; i++) {
                        world[i] = (char) (i % 317 < 23 ? random.nextInt(size) : j % size);
                    }
                    coder.flag(true, j % 16, j % 2 == 1);
                    coder.number(true, 14, j * 421);
                    coder.takeBlocks(world, LAYER, kinds, size, counts);
                    coder.writeBlocks(kinds, size);
                    if (j % 2 == 0) {
                        random.nextBytes(light);
                    } else {
                        java.util.Arrays.fill(light, (byte) 0);
                    }
                    coder.takeLight(light, 0);
                    coder.writeLight(j % 2 == 0, world, LAYER);
                    System.arraycopy(world, SECTION, world, 0, LAYER);
                }
                assertEquals(hash, java.util.Arrays.hashCode(coder.finish(2)));
            }
        }
    }
}
