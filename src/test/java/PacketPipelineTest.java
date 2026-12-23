import net.bichal.mods.celeris.core.memory.DeflateCompressionCodecTestAccess;
import net.bichal.mods.celeris.core.memory.PacketPipeline;
import net.bichal.mods.celeris.core.memory.backend.HeapMemoryBackend;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** What {@link PacketPipeline} does when something is wrong; {@code CodecCycleTest} has the round trips. */
class PacketPipelineTest {

    private static final int SIZE = 10_000;

    @Test
    void aFrameThatIsNotTheSizeItClaimsIsRefused() {
        try (MemoryBackend backend = new HeapMemoryBackend(); PacketPipeline pipeline = pipeline(backend)) {
            long src = backend.allocate(SIZE, 8);
            PacketPipeline.EncodedFrame frame = pipeline.encodeOutbound(src, 0, SIZE);
            assertTrue(frame.compressed());
            assertThrows(IllegalStateException.class,
                    () -> pipeline.decodeInbound(frame.handle(), 0, frame.size(), true, SIZE + 1));
            assertThrows(IllegalStateException.class,
                    () -> pipeline.decodeInbound(frame.handle(), 0, frame.size(), true, SIZE - 1));
            assertEquals(SIZE, pipeline.decodeInbound(frame.handle(), 0, frame.size(), true, SIZE).size());
        }
    }

    @Test
    void itSurvivesAFailedAllocation() {
        AtomicBoolean full = new AtomicBoolean();
        try (MemoryBackend backend = failing(full); PacketPipeline pipeline = pipeline(backend)) {
            long small = backend.allocate(SIZE, 8);
            long large = backend.allocate(SIZE * 10L, 8);
            pipeline.encodeOutbound(small, 0, SIZE);
            full.set(true);
            assertThrows(OutOfMemoryError.class, () -> pipeline.encodeOutbound(large, 0, SIZE * 10L));
            full.set(false);
            assertTrue(pipeline.encodeOutbound(small, 0, SIZE).compressed());
        }
    }

    private static PacketPipeline pipeline(MemoryBackend backend) {
        return new PacketPipeline(256, 3, backend, DeflateCompressionCodecTestAccess.create());
    }

    /** A heap backend with no memory left while {@code full} is set. */
    private static MemoryBackend failing(AtomicBoolean full) {
        MemoryBackend real = new HeapMemoryBackend();
        return (MemoryBackend) Proxy.newProxyInstance(PacketPipelineTest.class.getClassLoader(),
                new Class<?>[] {MemoryBackend.class}, (proxy, method, args) -> {
                    if (full.get() && method.getName().equals("allocate")) {
                        throw new OutOfMemoryError("full");
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
