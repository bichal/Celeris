package net.bichal.mods.celeris.platform;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModsTest {

    @Test
    void versionsAreComparedByTheirNumbers() {
        assertTrue(Mods.compareVersions("1.21.9", "1.21.10") < 0);
        assertTrue(Mods.compareVersions("26.1", "1.21.11") > 0);
        assertEquals(0, Mods.compareVersions("26.4-snapshot-3", "26.4"));
        assertEquals(0, Mods.compareVersions("1.21", "1.21.0"));
        assertTrue(Mods.compareVersions("", "1.20") < 0);
    }

    @Test
    void outsideAGameNothingIsThereAndNothingFails() {
        assertFalse(Mods.isLoaded("no_such_mod"));
        assertEquals("", Mods.versionOf("no_such_mod"));
        assertEquals("no_such_mod", Mods.nameOf("no_such_mod"));
        assertTrue(Mods.hasClass("java.lang.String"));
        assertFalse(Mods.hasClass("java.lang.Strin"));
    }
}
