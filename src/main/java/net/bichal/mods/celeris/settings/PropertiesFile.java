//? if fabric {
/*package net.bichal.mods.celeris.settings;

import net.bichal.mods.celeris.platform.Mods;
import net.bichal.mods.celeris.util.AtomicFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/^* {@link SettingsFile} as {@link java.util.Properties} write them: read on each start, so that one who edits the file starts again. ^/
final class PropertiesFile extends SettingsFile {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Settings");

    private final String name;
    private final Path file;

    /^* A setting's place in the file: what it is, and its value now. ^/
    private static final class Entry<T> {
        final Setting<T> setting;
        final String comment;
        volatile T value;

        Entry(String key, String comment, T def, T value) {
            this.setting = new Setting<>(key, def, () -> this.value, v -> this.value = v);
            this.comment = comment;
            this.value = value;
        }
    }

    /^* Not if there is a file that could neither be read nor moved out of the way: it stays as it is. ^/
    private boolean writable = true;
    private final Map<String, String> stored;
    private final List<Entry<?>> entries = new ArrayList<>();

    PropertiesFile(String mod, String name) {
        this(inConfigDir(mod + ".properties"), name);
    }

    /^* @param file null for the defaults alone, with nothing written ^/
    PropertiesFile(Path file, String name) {
        this.name = name;
        this.file = file;
        this.stored = read();
    }

    @Override
    public Setting<Integer> integer(String key, int def, int min, int max, String comment) {
        return setting(key, comment, def, "a number from " + min + " to " + max, text -> {
            try {
                int parsed = Integer.parseInt(text);
                return parsed < min || parsed > max ? null : parsed;
            } catch (NumberFormatException e) {
                return null;
            }
        }).within(min, max);
    }

    @Override
    public Setting<Boolean> bool(String key, boolean def, String comment) {
        return setting(key, comment, def, "true or false",
                text -> text.equalsIgnoreCase("true") ? Boolean.TRUE : text.equalsIgnoreCase("false") ? Boolean.FALSE : null);
    }

    @Override
    public Setting<String> string(String key, String def, String comment) {
        return setting(key, comment, def, "a text", text -> text);
    }

    @Override
    public <E extends Enum<E>> Setting<E> choice(String key, E def, String comment) {
        List<E> all = Arrays.asList(def.getDeclaringClass().getEnumConstants());
        return setting(key, comment, def, all.stream().map(PropertiesFile::text).collect(Collectors.joining(", ")),
                text -> all.stream().filter(constant -> constant.name().equalsIgnoreCase(text)).findFirst().orElse(null));
    }

    /^* @param parse null for a text that is no value of this setting ^/
    private <T> Setting<T> setting(String key, String comment, T def, String allowed, Function<String, T> parse) {
        String text = stored.get(key);
        T value = text == null ? def : parse.apply(text);
        if (value == null) {
            LOGGER.warn("{}: {}={} is not {}; using {}", file.getFileName(), key, text, allowed, text(def));
            value = def;
        }
        Entry<T> entry = new Entry<>(key, comment, def, value);
        entries.add(entry);
        return entry.setting;
    }

    /^* A value as the file has it. ^/
    private static String text(Object value) {
        return value instanceof Enum<?> constant ? constant.name().toLowerCase(Locale.ROOT) : String.valueOf(value);
    }

    @Override
    public List<Setting<?>> settings() {
        return entries.stream().<Setting<?>>map(entry -> entry.setting).toList();
    }

    /^*
     * Once every setting has been declared: writes the file if it lacks any, as after an update. Not before,
     * as the file is written whole and would lose the settings still to be declared.
     ^/
    @Override
    public void complete() {
        if (entries.stream().anyMatch(entry -> !stored.containsKey(entry.setting.toString()))) {
            save();
        }
    }

    /^* Or null outside a running game, as in unit tests. ^/
    private static Path inConfigDir(String fileName) {
        try {
            return Mods.configDir().resolve(fileName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Map<String, String> read() {
        if (file == null || !Files.isRegularFile(file)) {
            return Map.of();
        }
        try {
            return PropertiesText.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            // The defaults are about to be written over it, and it is the player's.
            Path aside = file.resolveSibling(file.getFileName() + ".unreadable");
            LOGGER.warn("Could not read {}; using the defaults, and keeping it as {}", file, aside.getFileName(), e);
            try {
                Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failure) {
                writable = false;
                LOGGER.warn("It could not be moved: it stays as it is, and settings are not saved", failure);
            }
            return Map.of();
        }
    }

    /^* There is no moment before it is read: that is done as it is made. ^/
    @Override
    public boolean isLoaded() {
        return true;
    }

    @Override
    public boolean atStartup(Setting<Boolean> setting) {
        return setting.get();
    }

    @Override
    public synchronized void save() {
        if (file == null || !writable) {
            return;
        }
        StringBuilder text = new StringBuilder("# " + name + " settings. Read at startup: restart after editing this file.\n");
        for (Entry<?> entry : entries) {
            text.append('\n');
            entry.comment.lines().forEach(line -> text.append("# ").append(line).append('\n'));
            text.append(entry.setting).append('=').append(PropertiesText.escape(text(entry.value))).append('\n');
        }
        try {
            AtomicFiles.write(file, text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOGGER.warn("Could not write {}", file, e);
        }
    }
}
*///?}
