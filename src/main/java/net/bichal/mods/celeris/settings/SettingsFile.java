package net.bichal.mods.celeris.settings;

//? if neoforge {
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
//?}

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The settings of a mod, declared once for both loaders: NeoForge keeps them in its own kind of file ({@code <mod>-client.toml} or
 * {@code <mod>-common.toml}), Fabric, which has none, in {@code <mod>.properties}. Both have the same names, limits and comments, and are
 * written with the defaults the first time.
 *
 * <pre>{@code
 * private static final SettingsFile FILE = SettingsFile.of("mymod", SettingsFile.Side.CLIENT, "My Mod");
 * public static final Setting<Integer> SPEED = FILE.integer("engine.speed", 4, 0, 8, """
 *         How fast it goes.
 *         """);
 * static { FILE.complete(); }
 * }</pre>
 *
 * <p>On NeoForge the mod registers {@code FILE.spec()} for {@code FILE.type()}. Until that has been read, {@link #get} answers with
 * the defaults, and {@link EarlySettings} with what the file says.
 */
public abstract class SettingsFile {

    /** Who has the settings: only players, or servers as well. */
    public enum Side {
        CLIENT, COMMON
    }

    SettingsFile() {
    }

    /** On Fabric both sides would be the same file, so a mod has one or the other on every loader. */
    private static final Map<String, Side> MADE = new ConcurrentHashMap<>();

    /**
     * The settings file of a mod, of which there is one.
     *
     * @param name what the mod is called, for the first line of the file
     * @throws IllegalStateException if it has one for the other side already
     */
    public static SettingsFile of(String mod, Side side, String name) {
        Side made = MADE.putIfAbsent(mod, side);
        if (made != null && made != side) {
            throw new IllegalStateException(mod + " has its settings in a file for " + made + " already");
        }
        //? if fabric {
        /*return new PropertiesFile(mod, name);
        *///?} else
        return new SpecFile(mod, side);
    }

    /**
     * Declares a number. Out of its limits, the file is taken not to say anything.
     *
     * @param key     {@code section.name}, or a name alone
     * @param comment for the file, in as many lines as it has
     */
    public abstract Setting<Integer> integer(String key, int def, int min, int max, String comment);

    public abstract Setting<Boolean> bool(String key, boolean def, String comment);

    public abstract Setting<String> string(String key, String def, String comment);

    /** Declares one of an enum's constants: in lower case in Fabric's file, which reads any case. */
    public abstract <E extends Enum<E>> Setting<E> choice(String key, E def, String comment);

    /** After the last one has been declared, once. */
    public abstract void complete();

    //? if neoforge {
    /** For {@code registerConfig}, once {@link #complete()} has been called. */
    public abstract ModConfigSpec spec();

    /** The kind of file that {@link #spec()} has to be registered as. */
    public abstract ModConfig.Type type();
    //?}

    /** All of them, in the order of the file. */
    public abstract List<Setting<?>> settings();

    /** Whether the loader has read the file. */
    public abstract boolean isLoaded();

    /** The value, or its default while the file has not been read. Any thread. */
    public final <T> T get(Setting<T> setting) {
        return isLoaded() ? setting.get() : setting.getDefault();
    }

    /** A switch that only counts when the game starts: {@link #get}, or what the file says while it is not loaded yet. */
    public abstract boolean atStartup(Setting<Boolean> setting);

    /** Writes the values set since the last time to the file. */
    public abstract void save();
}
