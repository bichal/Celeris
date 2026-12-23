import net.bichal.mods.celeris.core.memory.MemoryBus;
import net.bichal.mods.celeris.core.memory.backend.HeapMemoryBackend;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MemoryBusTest {

    @Test
    void channelsAreApart() {
        try (HeapMemoryBackend backend = new HeapMemoryBackend(); MemoryBus bus = new MemoryBus(backend)) {
            int a = bus.openChannel(100);
            int b = bus.openChannel();
            bus.writeLong(a, 8, 1L);
            bus.writeLong(b, 8, 2L);
            assertEquals(1L, bus.readLong(a, 8));
            byte[] out = new byte[8];
            bus.copyToHeap(b, 8, out, 0, 8);
            assertEquals(2, out[0]);

            bus.closeChannel(a);
            bus.closeChannel(a);
            assertThrows(IllegalStateException.class, () -> bus.readLong(a, 8));
            assertEquals(2L, bus.readLong(b, 8));
            assertThrows(IllegalArgumentException.class, () -> bus.openChannel(0));
            assertThrows(IllegalArgumentException.class, () -> bus.openChannel(Long.MAX_VALUE));
        }
    }

    @Test
    void closingItFreesEveryChannelAndTheBackendStays() {
        try (HeapMemoryBackend backend = new HeapMemoryBackend()) {
            MemoryBus bus = new MemoryBus(backend);
            int channel = bus.openChannel();
            bus.close();
            assertThrows(IllegalStateException.class, () -> bus.readLong(channel, 0));
            assertThrows(IllegalStateException.class, bus::openChannel);
            assertDoesNotThrow(() -> backend.free(backend.allocate(8, 8)));
        }
    }
}
