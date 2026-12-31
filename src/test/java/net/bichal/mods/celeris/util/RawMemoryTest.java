package net.bichal.mods.celeris.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RawMemoryTest {
    @Test
    void alignedZeroedAndReleasedOnce() {
        RawMemory block = RawMemory.allocate(31, 64);
        try {
            assertEquals(0, block.address & 63);
            for (int i = 0; i < 31; i++) assertEquals(0, RawMemory.UNSAFE.getByte(block.address + i));
        } finally {
            block.free();
            block.free();
        }
        assertThrows(IllegalArgumentException.class, () -> RawMemory.allocate(Long.MAX_VALUE, 64));
    }
}
