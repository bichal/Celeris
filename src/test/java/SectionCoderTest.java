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
                there.writeBlocks(world, LAYER, palette, 5, counts);
                there.ground();
                there.writeLight(true, world, LAYER, light, 0);
                there.writeLight(false, world, -1, light, 0);
                byte[] coded = there.finish(3);

                here.open(coded, 3, coded.length - 3);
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
                here.ground();
                here.readLight(true, back, LAYER, lit, 0);
                assertArrayEquals(light, lit);
                here.readLight(false, back, -1, lit, 0);
                assertArrayEquals(light, lit);
            }
        }
    }

    @Test
    void damageIsHarmless() {
        Random random = new Random(2);
        try (SectionCoder there = SectionCoder.create()) {
            there.start();
            there.writeBlocks(places(random, 5), LAYER, palette, 5, counts);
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
        assertThrows(IndexOutOfBoundsException.class, () -> coder.writeBlocks(world, LAYER + 1, palette, 5, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.writeBlocks(world, 0, palette, 5, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.writeBlocks(world, LAYER, palette, 6, counts));
        assertThrows(IllegalArgumentException.class, () -> coder.writeBlocks(world, LAYER, palette, 0, counts));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.writeLight(true, world, LAYER, light, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> coder.open(light, 1, light.length));
        assertThrows(IllegalArgumentException.class, () -> coder.readBlocks(world, LAYER, palette, 5, counts, 9, new byte[SECTION * 2], 0));
        world[LAYER + 5] = 5; // not in the palette
        assertThrows(IllegalArgumentException.class, () -> coder.writeBlocks(world, LAYER, palette, 5, counts));
        coder.close();
        coder.close();
        assertThrows(IllegalStateException.class, coder::start);
        assertThrows(IllegalStateException.class, () -> coder.finish(0));
    }
}
