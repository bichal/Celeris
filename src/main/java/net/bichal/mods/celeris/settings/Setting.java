package net.bichal.mods.celeris.settings;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** One value of a {@link SettingsFile}, whichever loader keeps it. */
public final class Setting<T> {

    private final String key;
    private final T defaultValue;
    private final Supplier<T> getter;
    private final Consumer<T> setter;
    private boolean reloads = true;
    private int min, max;

    /** @param key its section, if it has one, and its name, with a dot between them */
    Setting(String key, T defaultValue, Supplier<T> getter, Consumer<T> setter) {
        this.key = key;
        this.defaultValue = defaultValue;
        this.getter = getter;
        this.setter = setter;
    }

    /** Marks one that applies at once, or when the game starts: nothing has to be loaded again for it. */
    public Setting<T> withoutReload() {
        reloads = false;
        return this;
    }

    /** Whether what the mod has loaded has to be loaded again for a change to take effect. */
    public boolean reloads() {
        return reloads;
    }

    Setting<T> within(int min, int max) {
        this.min = min;
        this.max = max;
        return this;
    }

    /** The least a number can be. */
    public int min() {
        return min;
    }

    public int max() {
        return max;
    }

    /** Its name, without its section. */
    public String name() {
        return key.substring(key.indexOf('.') + 1);
    }

    public T get() {
        return getter.get();
    }

    public T getDefault() {
        return defaultValue;
    }

    /** Until {@link SettingsFile#save()}, only in memory. */
    public void set(T value) {
        setter.accept(value);
    }

    @Override
    public String toString() {
        return key;
    }
}
