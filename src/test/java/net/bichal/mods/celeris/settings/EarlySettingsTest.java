package net.bichal.mods.celeris.settings;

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
        return EarlySettings.isOn(Files.writeString(dir.resolve(file), text), "fast", false);
    }

    @Test
    void readsNeoForgesFile() throws IOException {
        String file = "celeris-common.toml";
        assertFalse(EarlySettings.isOn(dir.resolve(file), "fast", false), "no file");
        assertFalse(on(file, "#fast = true\ncompressionLevel = 1\nfast = false\n"));
        assertTrue(on(file, "#a comment\ncompressionLevel = 1\nfast = true\n"));
        assertTrue(on(file, "\tfast = true # on\n"));
        assertFalse(on(file, "breakfast = true\n"));
    }

    /** As {@link PropertiesFile} reads it, so that the settings screen shows what applies. */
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
        assertFalse(EarlySettings.isOn(file, "fast", false));
        assertFalse(on("celeris.properties", "fast=true\nother=\\u00zz\n"), "a broken escape");
    }

    @Test
    void whatTheFileDoesNotSayIsAsItWouldBe() throws IOException {
        assertTrue(EarlySettings.isOn(dir.resolve("none.toml"), "fast", true), "no file yet");
        assertTrue(EarlySettings.isOn(Files.writeString(dir.resolve("old.toml"), "slow = false\n"), "fast", true), "of a version without it");
        assertFalse(EarlySettings.isOn(Files.writeString(dir.resolve("new.toml"), "[world]\n\tfast = false\n"), "fast", true));
        assertFalse(EarlySettings.isOn(Files.writeString(dir.resolve("mod.properties"), "world.fast=false\n"), "fast", true));
    }

    @Test
    void invalidSwitchUsesTheDeclaredDefault() throws IOException {
        Path file = Files.writeString(dir.resolve("test.properties"), "section.fast=perhaps");
        assertTrue(EarlySettings.isOn(file, "fast", true));
        assertFalse(EarlySettings.isOn(file, "fast", false));
    }
}
