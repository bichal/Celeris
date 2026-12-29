package net.bichal.mods.celeris.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Arrays;

/**
 * What the loader knows: which mods are installed and what they are called, the game's version, and its folders. The same calls on
 * NeoForge, Forge and Fabric. Loads no class of the game, and all of it but {@link #nameOf} works while mixins are being chosen, before
 * the mods are there.
 */
public final class Mods {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Mods");

    private Mods() {
    }

    /** Whether a mod with this id is installed. */
    public static boolean isLoaded(String id) {
        try {
            //? if fabric {
            /*return net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(id);
            *///?} else {
            // Not FMLLoader.getCurrentOrNull(), which NeoForge 21.8 and older do not have.
            var list = net.neoforged.fml.loading.LoadingModList.get();
            return list != null && list.getModFileById(id) != null;
            //?}
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("Could not look up mod '{}'", id, e);
            return false;
        }
    }

    /** The first of these that is installed, or null. */
    public static String first(String... ids) {
        for (String id : ids) {
            if (isLoaded(id)) {
                return id;
            }
        }
        return null;
    }

    /** What an installed mod calls itself, or its id. */
    public static String nameOf(String id) {
        try {
            //? if fabric {
            /*return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id).orElseThrow().getMetadata().getName();
            *///?} else
            return net.neoforged.fml.ModList.get().getModContainerById(id).orElseThrow().getModInfo().getDisplayName();
        } catch (RuntimeException | LinkageError e) {
            return id;
        }
    }

    /** The version of an installed mod, or an empty text. */
    public static String versionOf(String id) {
        try {
            //? if fabric {
            /*return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id).orElseThrow().getMetadata().getVersion().getFriendlyString();
            *///?} else
            return net.neoforged.fml.loading.LoadingModList.get().getModFileById(id).getMods().get(0).getVersion().toString();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("The version of '{}' is not known", id, e);
            return "";
        }
    }

    /** The version of Minecraft that is running, such as 1.21.4, or an empty text if the loader does not say. */
    public static String gameVersion() {
        return versionOf("minecraft");
    }

    /** NeoForge, Forge or Fabric. */
    public static String loader() {
        //? if fabric {
        /*return "Fabric";
        *///?} else if >=1.20.2 {
        return "NeoForge";
        //?} else
        /*return "Forge";*/
    }

    /** The folder of the game or the server. */
    public static Path gameDir() {
        //? if fabric {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
        *///?} else
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
    }

    /** The folder of the settings. */
    public static Path configDir() {
        //? if fabric {
        /*return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
        *///?} else
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
    }

    /** Whether a class exists in what is running, without starting it: for what comes and goes between versions, and optional mods. */
    public static boolean hasClass(String name) {
        try {
            Class.forName(name, false, Mods.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError | RuntimeException e) { // the last on a server, for a class that only clients have
            return false;
        }
    }

    /** Which of two versions is later, by their numbers: 1.21.9 comes before 1.21.10. What follows them, as in 26.4-snapshot, does not count. */
    public static int compareVersions(String a, String b) {
        int[] x = numbers(a), y = numbers(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int order = Integer.compare(i < x.length ? x[i] : 0, i < y.length ? y[i] : 0);
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }

    private static int[] numbers(String version) {
        String plain = version.replaceFirst("[^0-9.].*", "");
        return Arrays.stream(plain.split("\\.")).filter(part -> !part.isEmpty()).mapToInt(Integer::parseInt).toArray();
    }
}
