//? if neoforge {
package net.bichal.mods.celeris.settings;

import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.List;

/** {@link SettingsFile} in NeoForge's own kind of file, which its screens and file watcher know. */
final class SpecFile extends SettingsFile {

    private final String mod;
    private final Side side;
    private final ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
    private final List<Setting<?>> settings = new ArrayList<>();
    private ModConfigSpec spec;

    SpecFile(String mod, Side side) {
        this.mod = mod;
        this.side = side;
    }

    @Override
    public Setting<Integer> integer(String key, int def, int min, int max, String comment) {
        return setting(key, describe(key, comment).defineInRange(key, def, min, max)).within(min, max);
    }

    @Override
    public Setting<Boolean> bool(String key, boolean def, String comment) {
        return setting(key, describe(key, comment).define(key, def));
    }

    @Override
    public Setting<String> string(String key, String def, String comment) {
        return setting(key, describe(key, comment).define(key, def));
    }

    @Override
    public <E extends Enum<E>> Setting<E> choice(String key, E def, String comment) {
        return setting(key, describe(key, comment).defineEnum(key, def));
    }

    /** With {@code <mod>.configuration.<name>} as what NeoForge's own screen looks its text up by. */
    private ModConfigSpec.Builder describe(String key, String comment) {
        return builder.comment(comment.lines().toArray(String[]::new))
                .translation(mod + ".configuration." + key.substring(key.indexOf('.') + 1));
    }

    private <T> Setting<T> setting(String key, ModConfigSpec.ConfigValue<T> value) {
        Setting<T> setting = new Setting<>(key, value.getDefault(), value::get, value::set);
        settings.add(setting);
        return setting;
    }

    @Override
    public void complete() {
        spec = builder.build();
    }

    @Override
    public ModConfigSpec spec() {
        return spec;
    }

    @Override
    public ModConfig.Type type() {
        return EarlySettings.type(side);
    }

    @Override
    public List<Setting<?>> settings() {
        return List.copyOf(settings);
    }

    @Override
    public boolean isLoaded() {
        return spec.isLoaded();
    }

    @Override
    public boolean atStartup(Setting<Boolean> setting) {
        return isLoaded() ? setting.get() : EarlySettings.isOn(mod, side, setting.name(), setting.getDefault());
    }

    @Override
    public void save() {
        spec.save();
    }
}
//?}
