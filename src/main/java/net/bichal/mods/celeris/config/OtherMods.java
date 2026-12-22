package net.bichal.mods.celeris.config;

/**
 * Installed mods that already do what {@code fastGameCompression} would: Celeris leaves that part to them.
 * Loads no game class (the mixin plugin asks).
 */
public final class OtherMods {

    private static final String[] PACKETS = {"krypton", "krypton_fnp", "pluto"};
    private static final String[] CHUNKS = {"c2me"};

    private OtherMods() {
    }

    /** Id of the mod that compresses the game's packets itself, or null. */
    public static String packets() {
        return installed(PACKETS);
    }

    /** Id of the mod that saves and loads chunks itself, or null. */
    public static String chunks() {
        return installed(CHUNKS);
    }

    private static String installed(String[] ids) {
        for (String id : ids) {
            if (isLoaded(id)) {
                return id;
            }
        }
        return null;
    }

    private static boolean isLoaded(String id) {
        try {
            //? if fabric {
            /*return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(id);
            *///?} else {
            // Not FMLLoader.getCurrentOrNull(), which NeoForge 21.8 and older do not have.
            var list = net.neoforged.fml.loading.LoadingModList.get();
            return list != null && list.getModFileById(id) != null;
            //?}
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
