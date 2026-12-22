package net.bichal.mods.celeris.mixin.storage;

import net.bichal.mods.celeris.core.memory.DeflateStreams;
import net.bichal.mods.celeris.core.memory.NativeDeflate;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * {@code fastGameCompression}: chunks saved and loaded, in the game's own format (deflate, the default). Only
 * applied with the setting on (CelerisMixinPlugin).
 */
@Mixin(RegionFileVersion.class)
public abstract class RegionFileVersionMixin {

    /** The id a region file stores with each chunk compressed with deflate. */
    private static final int CELERIS$DEFLATE = 2;
    /** The JDK's default, which the game uses. */
    private static final int CELERIS$LEVEL = 6;

    @Shadow
    @Final
    private int id;

    @Inject(method = "wrap(Ljava/io/OutputStream;)Ljava/io/OutputStream;", at = @At("HEAD"), cancellable = true)
    private void celeris$deflate(OutputStream out, CallbackInfoReturnable<OutputStream> cir) {
        if (id == CELERIS$DEFLATE && NativeDeflate.available()) {
            cir.setReturnValue(DeflateStreams.deflating(out, CELERIS$LEVEL));
        }
    }

    @Inject(method = "wrap(Ljava/io/InputStream;)Ljava/io/InputStream;", at = @At("HEAD"), cancellable = true)
    private void celeris$inflate(InputStream in, CallbackInfoReturnable<InputStream> cir) throws IOException {
        if (id == CELERIS$DEFLATE && NativeDeflate.available()) {
            cir.setReturnValue(DeflateStreams.inflating(in));
        }
    }
}
