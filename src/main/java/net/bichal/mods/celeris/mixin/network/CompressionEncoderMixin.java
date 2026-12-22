package net.bichal.mods.celeris.mixin.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.bichal.mods.celeris.network.PacketDeflate;
import net.minecraft.network.CompressionEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code fastGameCompression}: packets sent. Only applied with the setting on (CelerisMixinPlugin). */
@Mixin(CompressionEncoder.class)
public abstract class CompressionEncoderMixin {

    @Shadow
    private int threshold;

    @Inject(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Lio/netty/buffer/ByteBuf;)V",
            at = @At("HEAD"), cancellable = true)
    private void celeris$encode(ChannelHandlerContext context, ByteBuf in, ByteBuf out, CallbackInfo ci) {
        if (PacketDeflate.takes(in.readableBytes(), threshold)) {
            PacketDeflate.encode(in, out);
            ci.cancel();
        }
    }
}
