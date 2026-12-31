import net.bichal.mods.celeris.core.memory.BufferCodec;
import net.bichal.mods.celeris.core.memory.HeapDeflate;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class BufferCodecTest {

    @Test
    void partsKeepTheirPositionsAndOnlyTheirRemainingBytesAreCoded() {
        byte[] data = new byte[8192];
        new Random(38).nextBytes(data);
        ByteBuffer part = ByteBuffer.wrap(data, 11, 8000).slice().position(7).limit(7900);
        ByteBuffer direct = ByteBuffer.allocateDirect(8192).position(5).put(part.duplicate()).flip().position(5);
        ByteBuffer readOnly = part.asReadOnlyBuffer();
        var parts = List.of(part, readOnly, direct);
        int length = 3 * part.remaining();
        ByteBuffer stored = BufferCodec.compress(parts, length, 3);
        assertNotNull(stored);
        assertEquals(7, part.position());
        assertEquals(7, readOnly.position());
        assertEquals(5, direct.position());
        ByteBuffer result = BufferCodec.decompress(stored, length);
        assertNotNull(result);
        assertTrue(result.isDirect());
        assertEquals(ByteOrder.LITTLE_ENDIAN, result.order());
        for (int at = 0; at < length; at += part.remaining()) {
            assertEquals(part, result.slice(at, part.remaining()));
        }
        assertNull(BufferCodec.decompress(stored, length - 1));
        assertNull(BufferCodec.decompress(stored, length + 1));
        assertEquals(0, stored.position());
        assertNull(BufferCodec.compress(parts, length + 1, 3));
        assertNull(BufferCodec.compress(parts, length - 1, 3));
    }

    @Test
    void everyLevelRoundsAsBefore() {
        for (int i = -1; i <= 24; i++) {
            assertEquals(Math.max(1, Math.min(9, Math.round(i / 22.0 * 9))), HeapDeflate.deflateLevel(i));
        }
    }
}
