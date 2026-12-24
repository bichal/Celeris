//? if neoforge {
package net.bichal.mods.celeris;

//? if >=1.21 {
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
//?} else {
/*import net.bichal.mods.celeris.client.CelerisConfigScreen;
import net.bichal.mods.celeris.config.CelerisConfig;
*///?}
//? if >=1.21 {
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
//?}
//? if >=1.20.5 {
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
//?} else {
/*import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.client.ConfigScreenHandler.ConfigScreenFactory;
*///?}

/**
 * Client-only part of the NeoForge entry point: the Config button in the mod
 * list, which opens NeoForge's generated screen for {@code CelerisConfig}, or
 * before Minecraft 1.21, which has none, {@code CelerisConfigScreen}. Up to 1.20.5
 * {@code @Mod} cannot say that a class is for the client alone: there {@code Celeris} calls it.
 */
//? if >=1.21
@Mod(value = Celeris.MOD_ID, dist = Dist.CLIENT)
public final class CelerisClient {

    //? if >=1.21 {
    public CelerisClient(ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
    //?} else if >=1.20.5 {
    /*static void register(ModContainer modContainer) {
        modContainer.registerExtensionPoint(IConfigScreenFactory.class,
                (game, parent) -> new CelerisConfigScreen(parent, CelerisConfig.fastGameCompression(), CelerisConfig::set));
    }
    *///?} else {
    /*static void register() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenFactory.class, () -> new ConfigScreenFactory(
                (game, parent) -> new CelerisConfigScreen(parent, CelerisConfig.fastGameCompression(), CelerisConfig::set)));
    }
    *///?}
}
//?}
