package net.bichal.mods.celeris.mixin;

import net.bichal.mods.celeris.config.CelerisSettings;
import net.bichal.mods.celeris.config.OtherMods;
import net.bichal.mods.celeris.settings.EarlySettings;
import net.bichal.mods.celeris.settings.SettingsFile;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Decides at Mixin-config-load time (before any class is woven) which mixins
 * are applied: those of {@code fastGameCompression}, only with that setting on
 * and without a mod that does the same ({@link OtherMods}). Without it Celeris
 * changes nothing of the game's.
 */
public final class CelerisMixinPlugin implements IMixinConfigPlugin {

    private static final List<String> PACKET_MIXINS = List.of("network.CompressionEncoderMixin", "network.CompressionDecoderMixin");
    private static final String CHUNK_MIXIN = "storage.RegionFileVersionMixin";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        List<String> mixins = new ArrayList<>();
        if (EarlySettings.isOn("celeris", SettingsFile.Side.COMMON, CelerisSettings.FAST_GAME_COMPRESSION, false)) {
            if (leftTo(OtherMods.packets(), "packets") == null) {
                mixins.addAll(PACKET_MIXINS);
            }
            if (leftTo(OtherMods.chunks(), "chunks") == null) {
                mixins.add(CHUNK_MIXIN);
            }
        }
        return mixins;
    }

    private static String leftTo(String mod, String what) {
        if (mod != null) {
            LoggerFactory.getLogger("Celeris").info("fastGameCompression leaves the game's {} to {}, which is installed.", what, mod);
        }
        return mod;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
