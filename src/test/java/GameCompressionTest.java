import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.buffer.Unpooled;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.channel.embedded.EmbeddedChannel;
import net.bichal.mods.celeris.core.memory.DeflateStreams;
import net.bichal.mods.celeris.core.memory.NativeDeflate;
import net.bichal.mods.celeris.network.PacketDeflate;
import net.minecraft.network.CompressionDecoder;
import net.minecraft.network.CompressionEncoder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@code fastGameCompression} puts in place of the game's own compression, against the game's own. */
class GameCompressionTest {

    private static final int[] SIZES = {1024, 1025, 5000, 70_000, 2_000_000};
    private static final List<ByteBufAllocator> ALLOCATORS =
            List.of(PooledByteBufAllocator.DEFAULT, new UnpooledByteBufAllocator(false));

    @BeforeAll
    static void needsTheLibrary() {
        RequireNative.assumeOrFail(NativeDeflate.available(), "no native library for this platform");
    }

    @Test
    void theGameReadsPacketsWrittenHere() {
        for (int size : SIZES) {
            byte[] data = data(size);
            for (ByteBufAllocator allocator : ALLOCATORS) {
                for (boolean direct : new boolean[]{true, false}) {
                    ByteBuf in = (direct ? allocator.directBuffer() : allocator.heapBuffer()).writeZero(3).skipBytes(3).writeBytes(data);
                    ByteBuf out = direct ? allocator.directBuffer() : allocator.heapBuffer();
                    PacketDeflate.encode(in, out);
                    assertFalse(in.isReadable(), "all of it is taken");
                    in.release();
                    EmbeddedChannel game = new EmbeddedChannel(new CompressionDecoder(256, true));
                    assertTrue(game.writeInbound(out));
                    assertArrayEquals(data, bytes(game.readInbound()));
                    game.finishAndReleaseAll();
                }
            }
        }
    }

    @Test
    void readsPacketsTheGameWrites() {
        for (int size : SIZES) {
            byte[] data = data(size);
            EmbeddedChannel game = new EmbeddedChannel(new CompressionEncoder(256));
            assertTrue(game.writeOutbound(Unpooled.wrappedBuffer(data)));
            ByteBuf packet = game.readOutbound();
            assertEquals(size, readVarInt(packet));
            ByteBuf read = PacketDeflate.decode(PooledByteBufAllocator.DEFAULT, packet, size);
            assertNotNull(read);
            assertFalse(packet.isReadable());
            assertArrayEquals(data, bytes(read));
            packet.release();
            game.finishAndReleaseAll();
        }
    }

    @Test
    void leavesBadPacketsToTheGame() {
        byte[] data = data(5000);
        ByteBuf packet = Unpooled.directBuffer();
        PacketDeflate.encode(Unpooled.wrappedBuffer(data), packet);
        assertEquals(5000, readVarInt(packet));
        int start = packet.readerIndex();
        for (int wrong : new int[]{0, -1, 4999, 5001, 8_388_609}) {
            assertNull(PacketDeflate.decode(PooledByteBufAllocator.DEFAULT, packet, wrong), "declared " + wrong);
            assertEquals(start, packet.readerIndex(), "nothing read");
        }
        packet.setByte(start + 40, packet.getByte(start + 40) ^ 0x55);
        assertNull(PacketDeflate.decode(PooledByteBufAllocator.DEFAULT, packet, 5000));
        packet.release();
    }

    @Test
    void smallPacketsStayWithTheGame() {
        assertFalse(PacketDeflate.takes(300, 256));
        assertFalse(PacketDeflate.takes(2000, 4096));
        assertTrue(PacketDeflate.takes(2000, 256));
        assertFalse(PacketDeflate.takes(8_388_609, 256));
    }

    @Test
    void chunksReadBothWays() throws IOException {
        for (int size : new int[]{0, 1, 20_000, 3_000_000}) {
            byte[] data = data(size);
            ByteArrayOutputStream file = new ByteArrayOutputStream();
            try (OutputStream out = DeflateStreams.deflating(file, 6)) {
                for (int at = 0; at < size; ) { // in uneven pieces, as NBT is written
                    int piece = Math.min(size - at, 1 + at % 700);
                    if (piece == 1) {
                        out.write(data[at]);
                    } else {
                        out.write(data, at, piece);
                    }
                    at += piece;
                }
                assertEquals(0, file.size(), "nothing before it is closed");
            }
            assertArrayEquals(data, new InflaterInputStream(new ByteArrayInputStream(file.toByteArray())).readAllBytes());

            ByteArrayOutputStream jdk = new ByteArrayOutputStream();
            try (OutputStream out = new DeflaterOutputStream(jdk)) {
                out.write(data);
            }
            assertArrayEquals(data, DeflateStreams.inflating(new ByteArrayInputStream(jdk.toByteArray())).readAllBytes());
        }
    }

    @Test
    void readsSmallValuesAndTheEnd() throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(DeflateStreams.deflating(file, 1))) {
            out.writeInt(0xCAFEBABE);
            out.writeUTF("minecraft:stone");
            out.writeLong(-2L);
        }
        try (DataInputStream in = new DataInputStream(DeflateStreams.inflating(new ByteArrayInputStream(file.toByteArray())))) {
            assertEquals(0xCAFEBABE, in.readInt());
            assertEquals("minecraft:stone", in.readUTF());
            assertEquals(3, in.skipBytes(3));
            assertEquals(5, in.available());
            assertEquals(-1, in.readInt());
            assertEquals(0xFE, in.read());
            assertEquals(-1, in.read());
            assertThrows(EOFException.class, in::readInt);
        }
    }

    /** A chunk that barely compresses at one end and expands enormously at the other. */
    @Test
    void hugeExpansionIsRead() throws IOException {
        byte[] block = new byte[90_000];
        ByteArrayOutputStream jdk = new ByteArrayOutputStream();
        try (OutputStream out = new DeflaterOutputStream(jdk)) {
            for (int i = 0; i < 1000; i++) out.write(block);
        }
        try (InputStream in = DeflateStreams.inflating(new ByteArrayInputStream(jdk.toByteArray()))) {
            assertEquals(90_000_000, in.transferTo(OutputStream.nullOutputStream()));
        }
    }

    @Test
    void damagedChunksFailAsTheyDo() throws IOException {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (OutputStream out = DeflateStreams.deflating(file, 6)) {
            out.write(data(50_000));
        }
        byte[] cut = Arrays.copyOf(file.toByteArray(), file.size() / 2);
        assertThrows(EOFException.class, () -> DeflateStreams.inflating(new ByteArrayInputStream(cut)).readAllBytes());
    }

    @Test
    void aFailedSaveDoesNotReachTheFile() {
        boolean[] touched = {false};
        OutputStream file = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void close() {
                touched[0] = true;
            }
        };
        OutputStream out = DeflateStreams.deflating(file, 6);
        assertThrows(IOException.class, () -> {
            out.write(1);
            out.close();
        });
        assertFalse(touched[0], "closing is what saves a chunk");
    }

    private static byte[] bytes(ByteBuf buffer) {
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        buffer.release();
        return bytes;
    }

    private static int readVarInt(ByteBuf in) {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            byte b = in.readByte();
            value |= (b & 0x7F) << shift;
            if (b >= 0) {
                return value;
            }
        }
    }

    private static byte[] data(int size) {
        Random random = new Random(size);
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) {
            data[i] = random.nextInt(6) == 0 ? (byte) random.nextInt(50) : (byte) (i / 97 % 11);
        }
        return data;
    }

    @Test
    void slicedHeapPacketsDecodeToDirectMemory() {
        for (int size : new int[]{1500, 200_000}) {
            byte[] data = data(size);
            ByteBuf in = Unpooled.buffer(size + 9).writeZero(9).writeBytes(data).slice(9, size);
            ByteBuf out = Unpooled.buffer(size + 1024).slice(11, size + 512).clear().writeZero(7);
            try {
                PacketDeflate.encode(in, out);
                assertEquals(size, readVarInt(out.skipBytes(7)));
                int start = out.readerIndex();
                ByteBuf result = PacketDeflate.decode(PooledByteBufAllocator.DEFAULT, out, size);
                assertNotNull(result);
                assertTrue(result.isDirect());
                assertArrayEquals(data, bytes(result));
                assertFalse(out.isReadable());
                out.readerIndex(start);
                out.writerIndex(out.writerIndex() - 1);
                assertNull(PacketDeflate.decode(PooledByteBufAllocator.DEFAULT, out, size));
                assertEquals(start, out.readerIndex());
            } finally {
                in.release();
                out.release();
            }
        }
    }
}
