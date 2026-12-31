package net.bichal.mods.celeris.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the loader knows: which mods are installed and what they are called, the game's version, and its folders. The same calls on
 * NeoForge, Forge and Fabric. Loads no class of the game, and all of it but {@link #nameOf} works while mixins are being chosen, before
 * the mods are there.
 */
public final class Mods {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Mods");

    // While mixins load, a miss may still become a hit.
    private static final Set<String> CLASSES = ConcurrentHashMap.newKeySet();
    private static final Map<String, String> VERSIONS = new ConcurrentHashMap<>();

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
            /*return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getName()).orElse(id);
            *///?} else
            return net.neoforged.fml.ModList.get().getModContainerById(id).map(c -> c.getModInfo().getDisplayName()).orElse(id);
        } catch (RuntimeException | LinkageError e) {
            return id;
        }
    }

    /** The version of an installed mod, or an empty text. */
    public static String versionOf(String id) {
        try {
            String cached = VERSIONS.get(id);
            if (cached != null) {
                return cached;
            }
            String version;
            //? if fabric {
            /*version = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id)
                    .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
            *///?} else
            version = installedVersion(id);
            if (!version.isEmpty()) {
                VERSIONS.put(id, version);
            }
            return version;
        } catch (RuntimeException | LinkageError e) {
            LOGGER.debug("The version of '{}' is not known", id, e);
            return "";
        }
    }

    //? if neoforge {
    private static String installedVersion(String id) {
        var list = net.neoforged.fml.loading.LoadingModList.get();
        var file = list == null ? null : list.getModFileById(id);
        if (file != null) {
            for (var mod : file.getMods()) {
                if (id.equals(mod.getModId())) {
                    return mod.getVersion().toString();
                }
            }
        }
        return "";
    }
    //?}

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
            if (!CLASSES.contains(name)) {
                Class.forName(name, false, Mods.class.getClassLoader());
                CLASSES.add(name);
            }
            return true;
        } catch (ClassNotFoundException | LinkageError | RuntimeException e) { // the last on a server, for a class that only clients have
            return false;
        }
    }

    /** Which of two versions is later, by their numbers: 1.21.9 comes before 1.21.10. What follows them, as in 26.4-snapshot, does not count. */
    public static int compareVersions(String a, String b) {
        int i = 0, j = 0;
        while (true) {
            while (i < a.length() && a.charAt(i) == '.') i++;
            while (j < b.length() && b.charAt(j) == '.') j++;
            int x = end(a, i), y = end(b, j);
            if (x == i && y == j) return 0;
            while (i < x && a.charAt(i) == '0') i++;
            while (j < y && b.charAt(j) == '0') j++;
            int order = Integer.compare(x - i, y - j);
            if (order != 0) return order;
            while (i < x) {
                order = Character.compare(a.charAt(i++), b.charAt(j++));
                if (order != 0) return Integer.signum(order);
            }
        }
    }

    private static int end(String version, int from) {
        while (from < version.length() && version.charAt(from) >= '0' && version.charAt(from) <= '9') from++;
        return from;
    }
}
