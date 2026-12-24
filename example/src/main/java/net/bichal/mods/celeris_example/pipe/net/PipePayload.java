package net.bichal.mods.celeris_example.pipe.net;

import io.netty.buffer.ByteBuf;
import net.bichal.mods.celeris.network.CompressedPayload;
import net.bichal.mods.celeris_example.CelerisExample;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * One message to the client: either a {@code PipeSyncMessage} or a Celeris
 * {@code TransitDelta}, compressed with Celeris's {@code PayloadCompression}
 * ({@link CompressedPayload} holds the bytes and says whether they were).
 */
public record PipePayload(boolean delta, CompressedPayload body) implements CustomPacketPayload {

    public static final Type<PipePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CelerisExample.MOD_ID, "pipe_items"));

    public static final StreamCodec<ByteBuf, PipePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, PipePayload::delta,
            CompressedPayload.STREAM_CODEC, PipePayload::body,
            PipePayload::new);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
