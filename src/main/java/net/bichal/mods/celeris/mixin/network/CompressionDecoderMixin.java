package net.bichal.mods.celeris.mixin.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.bichal.mods.celeris.network.PacketDeflate;
import net.minecraft.network.CompressionDecoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** {@code fastGameCompression}: packets received. Only applied with the setting on (CelerisMixinPlugin). */
@Mixin(CompressionDecoder.class)
public abstract class CompressionDecoderMixin {

    /** Where the game, having read and checked the declared size, starts reading the compressed data. */
    //? if >=1.20.2 {
    @Inject(method = "decode", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/CompressionDecoder;setupInflaterInput(Lio/netty/buffer/ByteBuf;)V"),
            locals = org.spongepowered.asm.mixin.injection.callback.LocalCapture.CAPTURE_FAILSOFT)
    private void celeris$decode(ChannelHandlerContext context, ByteBuf in, List<Object> out, CallbackInfo ci, int size) {
    //?} else {
    /*@Inject(method = "decode", cancellable = true, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/network/FriendlyByteBuf;readableBytes()I"),
            locals = org.spongepowered.asm.mixin.injection.callback.LocalCapture.CAPTURE_FAILSOFT)
    private void celeris$decode(ChannelHandlerContext context, ByteBuf in, List<Object> out, CallbackInfo ci,
                                net.minecraft.network.FriendlyByteBuf sameAsIn, int size) {
    *///?}
        ByteBuf data = PacketDeflate.decode(context.alloc(), in, size);
        if (data != null) {
            out.add(data);
            ci.cancel();
        }
    }
}
