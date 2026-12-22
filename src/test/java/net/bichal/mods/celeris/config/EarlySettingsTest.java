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

    @Test
    void readsEachLoadersFile() throws IOException {
        assertFalse(EarlySettings.isOn(dir, "fast"), "no file");
        for (String file : new String[]{"celeris-common.toml", "celeris-local.toml", "celeris.properties"}) {
            Files.writeString(dir.resolve(file), "#fast = true\ncompressionLevel = 1\nfast = false\n");
            assertFalse(EarlySettings.isOn(dir, "fast"), file);
            Files.writeString(dir.resolve(file), "#a comment\n\tfast = true # on\n");
            assertTrue(EarlySettings.isOn(dir, "fast"), file);
            assertFalse(EarlySettings.isOn(dir, "ast"), file);
            Files.delete(dir.resolve(file));
        }
    }

    @Test
    void anUnreadableFileIsOff() throws IOException {
        Files.write(dir.resolve("celeris.properties"), new byte[]{(byte) 0xFF, (byte) 0xFE, 'f', 'a', 's', 't', '\n'});
        assertFalse(EarlySettings.isOn(dir, "fast"));
    }
}
