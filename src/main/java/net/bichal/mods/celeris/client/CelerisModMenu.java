//? if fabric {
/*package net.bichal.mods.celeris.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.bichal.mods.celeris.config.CelerisFabricConfig;

/^*
 * Mod Menu entrypoint (fabric.mod.json "modmenu"): the Config button next to
 * Celeris in Mod Menu's list. Mod Menu is optional; without it this class is
 * never loaded.
 ^/
public final class CelerisModMenu implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new CelerisConfigScreen(parent, CelerisFabricConfig.fastGameCompression(), CelerisFabricConfig::set);
    }
}
*///?}
