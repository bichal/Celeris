import net.bichal.mods.celeris.core.memory.backend.HeapMemoryBackend;
import net.bichal.mods.celeris.core.memory.backend.MemoryBackend;
import net.bichal.mods.celeris.core.memory.backend.UnsafeMemoryBackend;

import java.util.List;

/** The memory backends in the jar of the Minecraft version being built. */
final class MemoryBackends {

    private MemoryBackends() {
    }

    /** A new one of each. */
    static List<MemoryBackend> all() {
        return List.of(
                //? if >=1.20.5
                new net.bichal.mods.celeris.core.memory.backend.FfmMemoryBackend(),
                new HeapMemoryBackend(),
                new UnsafeMemoryBackend());
    }
}
