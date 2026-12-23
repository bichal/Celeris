package net.bichal.mods.celeris.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Bytes as {@link PayloadCompression} sends them: {@code data}, whether it is compressed, and its size once it is
 * not. A mod puts one in a payload type of its own, with {@link #STREAM_CODEC} for that part of it, and
 * gets the bytes back with {@link PayloadCompression#decompress}.
 */
public record CompressedPayload(byte[] data, boolean compressed, int originalSize) {

    /** Most bytes of {@link #data}, compressed or not. {@link PayloadCompression#compress} refuses more. */
    public static final int MAX_COMPRESSED_PAYLOAD_SIZE = 1024 * 1024;

    public static final StreamCodec<ByteBuf, CompressedPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.byteArray(MAX_COMPRESSED_PAYLOAD_SIZE), CompressedPayload::data,
            ByteBufCodecs.BOOL, CompressedPayload::compressed,
            ByteBufCodecs.VAR_INT, CompressedPayload::originalSize,
            CompressedPayload::new);
}
