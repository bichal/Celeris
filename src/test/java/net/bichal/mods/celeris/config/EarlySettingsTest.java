package net.bichal.mods.celeris.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EarlySettingsTest {

    @TempDir
    Path dir;

    private boolean on(String file, String text) throws IOException {
        return EarlySettings.isOn(Files.writeString(dir.resolve(file), text), "fast");
    }

    @Test
    void readsNeoForgesFile() throws IOException {
        String file = "celeris-common.toml";
        assertFalse(EarlySettings.isOn(dir.resolve(file), "fast"), "no file");
        assertFalse(on(file, "#fast = true\ncompressionLevel = 1\nfast = false\n"));
        assertTrue(on(file, "#a comment\ncompressionLevel = 1\nfast = true\n"));
        assertTrue(on(file, "\tfast = true # on\n"));
        assertFalse(on(file, "breakfast = true\n"));
    }

    /** As {@code CelerisFabricConfig} reads it, so that the settings screen shows what applies. */
    @Test
    void readsFabricsFileAsPropertiesDo() throws IOException {
        String file = "celeris.properties";
        assertTrue(on(file, "# a comment\ncompressionLevel=1\nfast=true\n"));
        assertTrue(on(file, "fast: TRUE \n"));
        assertFalse(on(file, "fast=true # on\n"));
        assertFalse(on(file, "#fast=true\nfast=false\n"));
    }

    @Test
    void anUnreadableFileIsOff() throws IOException {
        Path file = dir.resolve("celeris.properties");
        Files.write(file, new byte[]{(byte) 0xFF, (byte) 0xFE, 'f', 'a', 's', 't', '\n'});
        assertFalse(EarlySettings.isOn(file, "fast"));
        assertFalse(on("celeris.properties", "fast=true\nother=\\u00zz\n"), "a broken escape");
    }
}
