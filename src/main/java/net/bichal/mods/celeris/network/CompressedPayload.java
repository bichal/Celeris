package net.bichal.mods.celeris.network;

//? if >=1.20.5 {
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
//?} else {
/*import net.minecraft.network.FriendlyByteBuf;
*///?}

/**
 * Bytes as {@link PayloadCompression} sends them: {@code data}, whether it is compressed, and its size once it is
 * not. A mod puts one in a payload type of its own, with {@code STREAM_CODEC} for that part of it, and
 * gets the bytes back with {@link PayloadCompression#decompress}. Minecraft 1.20.4 and older have no codecs for
 * payloads: there it is {@code write} and {@code read}, for the same bytes.
 */
public record CompressedPayload(byte[] data, boolean compressed, int originalSize) {

    /**
     * Most bytes of {@link #data}, compressed or not. {@link PayloadCompression#compress} refuses more. The game takes 1 MB per payload: the rest is
     * for the header, and for what a mod puts beside it.
     */
    public static final int MAX_COMPRESSED_PAYLOAD_SIZE = 1024 * 1024 - 1024;

    //? if >=1.20.5 {
    public static final StreamCodec<ByteBuf, CompressedPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.byteArray(MAX_COMPRESSED_PAYLOAD_SIZE), CompressedPayload::data,
            ByteBufCodecs.BOOL, CompressedPayload::compressed,
            ByteBufCodecs.VAR_INT, CompressedPayload::originalSize,
            CompressedPayload::new);
    //?} else {
    /*public void write(FriendlyByteBuf out) {
        if (data.length > MAX_COMPRESSED_PAYLOAD_SIZE) {
            throw new io.netty.handler.codec.EncoderException(data.length + " bytes are over the maximum of " + MAX_COMPRESSED_PAYLOAD_SIZE);
        }
        out.writeByteArray(data);
        out.writeBoolean(compressed);
        out.writeVarInt(originalSize);
    }

    public static CompressedPayload read(FriendlyByteBuf in) {
        return new CompressedPayload(in.readByteArray(MAX_COMPRESSED_PAYLOAD_SIZE), in.readBoolean(), in.readVarInt());
    }
    *///?}
}
