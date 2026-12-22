package net.bichal.mods.celeris.mixin;

import net.bichal.mods.celeris.config.CelerisSettings;
import net.bichal.mods.celeris.config.EarlySettings;
import net.bichal.mods.celeris.config.OtherMods;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Decides at Mixin-config-load time (before any class is woven) which mixins
 * are applied: those of {@code fastGameCompression} only with that setting on,
 * so without it Celeris changes nothing of the game's, and without a mod that
 * does the same ({@link OtherMods}), and
 * {@code FriendlyByteBufMixin} only where it can load. That mixin implements
 * {@code SegmentAccess} and references {@code MemorySegment} in its own
 * signature, so its class file is preview-marked -- it can only be woven
 * on a JVM running with {@code --enable-preview}. This plugin itself must
 * never reference any {@code java.lang.foreign} type, or it would carry
 * the same preview marking and defeat the point.
 */
public final class CelerisMixinPlugin implements IMixinConfigPlugin {

    private static final String FRIENDLY_BYTE_BUF_MIXIN = "network.FriendlyByteBufMixin";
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
        if (mixinClassName.endsWith(FRIENDLY_BYTE_BUF_MIXIN)) {
            return isFfmClassLoadable();
        }
        return true;
    }

    /**
     * Checks, via reflection only, whether {@code FfmMemoryBackend} (and
     * therefore the FFM API it depends on) can actually be loaded on this
     * JVM. Deliberately never references {@code java.lang.foreign} or
     * {@code FfmMemoryBackend} by static type -- only {@link Class#forName}
     * -- so this class itself stays free of the preview marking.
     */
    @SuppressWarnings("JavadocReference")
    private boolean isFfmClassLoadable() {
        try {
            Class.forName("net.bichal.mods.celeris.core.memory.backend.FfmMemoryBackend");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        List<String> mixins = new ArrayList<>();
        if (isFfmClassLoadable()) {
            mixins.add(FRIENDLY_BYTE_BUF_MIXIN);
        }
        if (EarlySettings.isOn(CelerisSettings.FAST_GAME_COMPRESSION)) {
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
