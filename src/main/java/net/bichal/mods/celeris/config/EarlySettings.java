package net.bichal.mods.celeris.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Settings that decide which mixins are applied, read straight from the config file: that is before either
 * loader has read it. Loads no game class.
 */
public final class EarlySettings {

    /** The file's names: NeoForge's up to 26.2 and from 26.3 on, and Fabric's. */
    private static final List<String> FILES = List.of("celeris-common.toml", "celeris-local.toml", "celeris.properties");

    private EarlySettings() {
    }

    /** Whether the file says {@code key = true}. False without a file, or when it cannot be read. */
    public static boolean isOn(String key) {
        return isOn(configDirectory(), key);
    }

    static boolean isOn(Path directory, String key) {
        Pattern line = Pattern.compile("\\s*" + Pattern.quote(key) + "\\s*=\\s*true\\s*(#.*)?");
        for (String name : FILES) {
            Path file = directory.resolve(name);
            if (Files.isRegularFile(file)) {
                try (var lines = Files.lines(file)) {
                    if (lines.anyMatch(text -> line.matcher(text).matches())) {
                        return true;
                    }
                } catch (IOException | java.io.UncheckedIOException e) {
                    return false;
                }
            }
        }
        return false;
    }

    private static Path configDirectory() {
        //? if fabric {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
        *///?} else
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
    }
}
