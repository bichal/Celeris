package net.bichal.mods.celeris.config;

import net.bichal.mods.celeris.platform.Mods;

/**
 * Installed mods that already do what {@code fastGameCompression} would: Celeris leaves that part to them.
 * Loads no game class (the mixin plugin asks).
 */
public final class OtherMods {

    private OtherMods() {
    }

    /** Id of the mod that compresses the game's packets itself, or null. */
    public static String packets() {
        return Mods.first("krypton", "krypton_fnp", "pluto");
    }

    /** Id of the mod that saves and loads chunks itself, or null. */
    public static String chunks() {
        return Mods.first("c2me");
    }
}
