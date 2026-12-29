package net.bichal.mods.celeris.config;

import net.bichal.mods.celeris.settings.EarlySettings;
import net.bichal.mods.celeris.settings.Setting;
import net.bichal.mods.celeris.settings.SettingsFile;

/**
 * Celeris's own settings: {@code config/celeris-common.toml} on NeoForge, where the in-game screen (Mods &gt; Celeris &gt; Config)
 * edits them, and {@code config/celeris.properties} on Fabric. Feeds {@link CelerisSettings}.
 */
public final class CelerisConfig {

    public static final SettingsFile FILE = SettingsFile.of("celeris", SettingsFile.Side.COMMON, "Celeris");

    public static final Setting<Integer> COMPRESSION_LEVEL = FILE.integer("compressionLevel", CelerisSettings.DEFAULT_COMPRESSION_LEVEL,
            CelerisSettings.MIN_COMPRESSION_LEVEL, CelerisSettings.MAX_COMPRESSION_LEVEL, """
            Compression level for Celeris network payloads (deflate, the network format).
            0 sends them uncompressed (least CPU, most bandwidth), 1 is the fastest, 9 the smallest packets.
            Only the sender's level matters; a change applies to the next packet.
            """);
    /** As the file has it. What applies is what it said when the game started ({@link EarlySettings}): it decides which mixins are applied. */
    public static final Setting<Boolean> FAST_GAME_COMPRESSION = FILE.bool(CelerisSettings.FAST_GAME_COMPRESSION, false, """
            EXPERIMENTAL. The game's own compression on native code too: network packets and saved chunks,
            1.5 to 3 times faster in the same format, so worlds and other players' games need nothing. It changes
            how the game does both: another mod that replaces them may stop working. What Krypton or C2ME
            already do is left to them. Restart the game or server after changing it.
            """);

    static {
        FILE.complete();
    }

    private CelerisConfig() {
    }

    /** Points {@link CelerisSettings} at this file; the default applies until the file is loaded. */
    public static void install() {
        CelerisSettings.compressionLevelSource(() -> FILE.get(COMPRESSION_LEVEL));
    }

    /** Both settings at once, from {@code CelerisConfigScreen}: saved if they changed. */
    public static void set(int compressionLevel, boolean fastGameCompression) {
        if (compressionLevel != COMPRESSION_LEVEL.get() || fastGameCompression != FAST_GAME_COMPRESSION.get()) {
            COMPRESSION_LEVEL.set(compressionLevel);
            FAST_GAME_COMPRESSION.set(fastGameCompression);
            FILE.save();
        }
    }
}
