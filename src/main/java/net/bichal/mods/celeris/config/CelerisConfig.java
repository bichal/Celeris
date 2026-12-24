//? if neoforge {
package net.bichal.mods.celeris.config;

import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * NeoForge config file ({@code config/celeris-common.toml}) and the values the
 * in-game screen (Mods &gt; Celeris &gt; Config) edits. Feeds {@link CelerisSettings}.
 */
public final class CelerisConfig {

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue COMPRESSION_LEVEL;
    /** Read from the file before this spec is (see {@link EarlySettings}): it decides which mixins are applied. */
    public static final ModConfigSpec.BooleanValue FAST_GAME_COMPRESSION;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        COMPRESSION_LEVEL = b.comment("Compression level for Celeris network payloads (deflate, the network format).",
                        "0 sends them uncompressed (least CPU, most bandwidth), 1 is the fastest, 9 the smallest packets.",
                        "Only the sender's level matters; a change applies to the next packet.")
                .translation("celeris.configuration.compressionLevel")
                .defineInRange("compressionLevel", CelerisSettings.DEFAULT_COMPRESSION_LEVEL,
                        CelerisSettings.MIN_COMPRESSION_LEVEL, CelerisSettings.MAX_COMPRESSION_LEVEL);
        FAST_GAME_COMPRESSION = b.comment("EXPERIMENTAL. The game's own compression on native code too: network packets and saved chunks,",
                        "1.5 to 3 times faster in the same format, so worlds and other players' games need nothing. It changes",
                        "how the game does both: another mod that replaces them may stop working. What Krypton or C2ME",
                        "already do is left to them. Restart the game or server after changing it.")
                .translation("celeris.configuration.fastGameCompression")
                .define(CelerisSettings.FAST_GAME_COMPRESSION, false);
        SPEC = b.build();
    }

    private CelerisConfig() {}

    /** Points {@link CelerisSettings} at this file; the default applies until the file is loaded. */
    public static void install() {
        CelerisSettings.compressionLevelSource(() -> SPEC.isLoaded()
                ? COMPRESSION_LEVEL.get()
                : CelerisSettings.DEFAULT_COMPRESSION_LEVEL);
    }

    /** As the file has it; what applies is what it said when the game started (see {@link EarlySettings}). */
    public static boolean fastGameCompression() {
        return FAST_GAME_COMPRESSION.get();
    }

    /** Both settings at once, from {@code CelerisConfigScreen}: saved if they changed. */
    public static void set(int compressionLevel, boolean fastGameCompression) {
        if (compressionLevel != COMPRESSION_LEVEL.get() || fastGameCompression != FAST_GAME_COMPRESSION.get()) {
            COMPRESSION_LEVEL.set(compressionLevel);
            FAST_GAME_COMPRESSION.set(fastGameCompression);
            SPEC.save();
        }
    }

    public static ModConfig.Type type() {
        return EarlySettings.type();
    }
}
//?}
