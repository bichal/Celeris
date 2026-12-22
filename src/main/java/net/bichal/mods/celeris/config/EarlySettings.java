package net.bichal.mods.celeris.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Settings that decide which mixins are applied, read straight from the config file: that is before either
 * loader has read it. Loads no game class.
 */
public final class EarlySettings {

    private EarlySettings() {
    }

    /** Whether the file says {@code key = true}. False without a file, or when it cannot be read. */
    public static boolean isOn(String key) {
        return isOn(file(), key);
    }

    /**
     * Both kinds of file are read as properties, which is what Fabric's is. In NeoForge's, written by its own
     * config library, a line of a plain {@code key = value} means the same but for a comment after the value.
     */
    static boolean isOn(Path file, String key) {
        Properties settings = new Properties();
        try (Reader in = Files.newBufferedReader(file)) {
            settings.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
        String value = settings.getProperty(key, "");
        if (file.toString().endsWith(".toml") && value.indexOf('#') >= 0) {
            value = value.substring(0, value.indexOf('#'));
        }
        return Boolean.parseBoolean(value.trim());
    }

    /** The one file the running loader and version use: another one may be left from before an update. */
    private static Path file() {
        //? if fabric {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("celeris.properties");
        *///?} else {
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get()
                .resolve("celeris-" + type().name().toLowerCase(java.util.Locale.ROOT) + ".toml");
        //?}
    }

    //? if neoforge {
    /**
     * COMMON (loaded on each side, not synced); from NeoForge 26.3 the types are
     * CLIENT, SYNCED and LOCAL, where LOCAL is what COMMON was. Looked up by name
     * so one jar runs on both. Here because {@link CelerisConfig} needs classes
     * that are not there yet when mixins are applied.
     */
    static net.neoforged.fml.config.ModConfig.Type type() {
        for (var type : net.neoforged.fml.config.ModConfig.Type.values()) {
            if (type.name().equals("COMMON")) {
                return type;
            }
        }
        return net.neoforged.fml.config.ModConfig.Type.valueOf("LOCAL");
    }
    //?}
}
