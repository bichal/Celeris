package net.bichal.mods.celeris.platform;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModsTest {
    private static boolean started;

    private static class OptionalMod {
        static {
            started = true;
        }
    }

    @Test
    void lookingForAClassDoesNotStartIt() {
        for (int i = 0; i < 2; i++) {
            assertTrue(Mods.hasClass(OptionalMod.class.getName()));
            assertFalse(Mods.hasClass("missing.mod.DoesNotExist"));
        }
        assertFalse(started);
    }

    @Test
    void versionsCompareNumbersOnlyUntilTheSuffix() {
        assertTrue(Mods.compareVersions("1.21.9", "1.21.10") < 0);
        assertTrue(Mods.compareVersions("26.4-snapshot-9", "26.3") > 0);
        assertEquals(0, Mods.compareVersions("1..02.000", "1.2+45"));
        assertEquals(0, Mods.compareVersions("", "0.0"));
        assertTrue(Mods.compareVersions("1.999999999999", "1.1000000000000") < 0);
    }
}
