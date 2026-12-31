package net.bichal.mods.celeris.settings;

import net.bichal.mods.celeris.platform.Mods;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Switches read straight from the file of a mod's settings, before the loader has read it: those that decide which mixins are applied,
 * or that count while the game starts. Loads no class of the game, nor of NeoForge's settings.
 */
public final class EarlySettings {

    private EarlySettings() {
    }

    /**
     * What the file says a switch is.
     *
     * @param mod       as {@link SettingsFile#of} was given it
     * @param name      without its section
     * @param otherwise without a file, or if it does not say or cannot be read
     */
    public static boolean isOn(String mod, SettingsFile.Side side, String name, boolean otherwise) {
        return isOn(file(mod, side), name, otherwise);
    }

    /**
     * Both kinds of file are read as properties, which is what Fabric's is. In NeoForge's, written by its own
     * config library, a line of a plain {@code key = value} means the same but for a comment after the value.
     */
    static boolean isOn(Path file, String name, boolean otherwise) {
        Properties settings = new Properties();
        try (Reader in = Files.newBufferedReader(file)) {
            settings.load(in);
        } catch (IOException | IllegalArgumentException e) {
            return otherwise;
        }
        String value = settings.getProperty(name);
        if (value == null) {
            // Fabric's have the section in the name.
            String suffix = "." + name;
            for (Object key : settings.keySet()) {
                if (((String) key).endsWith(suffix)) {
                    value = settings.getProperty((String) key);
                    break;
                }
            }
        }
        if (value == null) {
            return otherwise;
        }
        if (file.toString().endsWith(".toml") && value.indexOf('#') >= 0) {
            value = value.substring(0, value.indexOf('#'));
        }
        value = value.strip();
        return value.equalsIgnoreCase("true") || otherwise && !value.equalsIgnoreCase("false");
    }

    /** The one file the running loader and version use: another one may be left from before an update. */
    private static Path file(String mod, SettingsFile.Side side) {
        //? if fabric {
        /*return Mods.configDir().resolve(mod + ".properties");
        *///?} else
        return Mods.configDir().resolve(mod + "-" + type(side).name().toLowerCase(Locale.ROOT) + ".toml");
    }

    //? if neoforge {
    /**
     * CLIENT, or COMMON (loaded on each side, not synced); from NeoForge 26.3 the types are CLIENT, SYNCED and LOCAL, where LOCAL is
     * what COMMON was. Looked up by name so that one jar runs on both. Here because {@link SpecFile} needs classes that are not there yet
     * when mixins are applied.
     */
    static net.neoforged.fml.config.ModConfig.Type type(SettingsFile.Side side) {
        for (var type : net.neoforged.fml.config.ModConfig.Type.values()) {
            if (type.name().equals(side.name())) {
                return type;
            }
        }
        return net.neoforged.fml.config.ModConfig.Type.valueOf("LOCAL");
    }
    //?}
}
