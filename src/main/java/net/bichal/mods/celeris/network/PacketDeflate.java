package net.bichal.mods.celeris.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import net.bichal.mods.celeris.core.memory.NativeDeflate;

/**
 * The game's packet compression on native deflate, for {@code fastGameCompression}: the same format, so the
 * other side needs nothing. Works on the buffers' own memory where Netty gives its address, and otherwise
 * through arrays.
 */
public final class PacketDeflate {

    /** The game's own limit on a packet's size, before compression. */
    private static final int MAX_PACKET = 8_388_608;
    /** The JDK's default, which the game uses. */
    private static final int LEVEL = 6;

    private PacketDeflate() {
    }

    /** Whether a packet of {@code size} bytes is compressed here; the game deals with the others. */
    public static boolean takes(int size, int threshold) {
        return size >= threshold && size >= NativeDeflate.MIN_COMPRESS_BYTES && size <= MAX_PACKET && NativeDeflate.available();
    }

    /** Writes what {@code in} holds to {@code out}, compressed, after its size: a compressed packet's body. */
    public static void encode(ByteBuf in, ByteBuf out) {
        int size = in.readableBytes();
        writeVarInt(out, size);
        int capacity = NativeDeflate.bound(size);
        out.ensureWritable(capacity);
        int written;
        if (in.hasMemoryAddress() && out.hasMemoryAddress()) {
            written = NativeDeflate.compress(in.memoryAddress() + in.readerIndex(), size,
                    out.memoryAddress() + out.writerIndex(), capacity, LEVEL);
            out.writerIndex(out.writerIndex() + written);
        } else if (in.hasArray() && out.hasArray() && in.array() != out.array()) {
            written = NativeDeflate.compress(in.array(), in.arrayOffset() + in.readerIndex(), size,
                    out.array(), out.arrayOffset() + out.writerIndex(), capacity, LEVEL);
            out.writerIndex(out.writerIndex() + written);
        } else {
            byte[] data = new byte[size], packed = new byte[capacity];
            in.getBytes(in.readerIndex(), data);
            written = NativeDeflate.compress(data, 0, size, packed, 0, capacity, LEVEL);
            out.writeBytes(packed, 0, written);
        }
        if (written == 0) {
            throw new IllegalStateException("Celeris: a packet of " + size + " bytes did not compress into " + capacity);
        }
        in.skipBytes(size);
    }

    /**
     * Decompresses all of {@code in} into a new buffer of {@code size} bytes, or returns null, having read
     * nothing, when it does not hold exactly that: the game then reads it itself, and says what is wrong.
     */
    public static ByteBuf decode(ByteBufAllocator allocator, ByteBuf in, int size) {
        if (size <= 0 || size > MAX_PACKET || !NativeDeflate.available()) {
            return null;
        }
        int packed = in.readableBytes();
        ByteBuf out = allocator.directBuffer(size, size);
        boolean success = false;
        try {
            int written;
            if (in.hasMemoryAddress() && out.hasMemoryAddress()) {
                written = NativeDeflate.decompress(in.memoryAddress() + in.readerIndex(), packed,
                        out.memoryAddress(), size);
            } else if (in.hasArray() && out.hasMemoryAddress()) {
                written = NativeDeflate.decompress(in.array(), in.arrayOffset() + in.readerIndex(), packed,
                        out.memoryAddress(), size);
            } else {
                byte[] source = new byte[packed], data = new byte[size];
                in.getBytes(in.readerIndex(), source);
                written = NativeDeflate.decompress(source, 0, packed, data, 0, size);
                if (written == size) {
                    out.setBytes(0, data);
                }
            }
            if (written != size) {
                return null;
            }
            out.writerIndex(size);
            in.skipBytes(packed);
            success = true;
            return out;
        } finally {
            if (!success) {
                out.release();
            }
        }
    }

    private static void writeVarInt(ByteBuf out, int value) {
        while ((value & ~0x7F) != 0) {
            out.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }
}
