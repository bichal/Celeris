package net.bichal.mods.celeris.core.memory.backend;

import net.bichal.mods.celeris.util.LoadFailures;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides once, for the whole JVM lifetime, which {@link MemoryBackend}
 * Celeris runs on:
 *
 * <ol>
 *   <li>With {@code -Dceleris.compatMode=true}, always {@link HeapMemoryBackend}
 *       -- no detection attempted, no FFM class ever touched.</li>
 *   <li>Otherwise, the first of {@link #OFF_HEAP_BACKEND_CLASSES} that survives
 *       one real allocation. A JVM where FFM is a preview feature that is not
 *       enabled, or missing, raises a variety of errors depending on version and
 *       classloading state -- {@code NoClassDefFoundError},
 *       {@code UnsupportedClassVersionError}, {@code IllegalAccessError},
 *       or a plain {@code ExceptionInInitializerError} -- so the probe
 *       catches {@code Throwable} deliberately rather than guessing which
 *       one applies for a given JDK build.</li>
 *   <li>If none does, {@link HeapMemoryBackend}, with the concrete reasons
 *       logged once, so a support report shows exactly why instead of just
 *       "it's slow".</li>
 * </ol>
 *
 * <p>Every caller after the first gets the same instance without repeating the
 * probe. This class names no FFM type, so it loads cleanly even on a JVM where
 * they don't exist: only {@link #probe} ever touches them, by class name.
 *
 * <p>External consumers should not call this class directly -- use
 * {@code net.bichal.mods.celeris.api.CelerisFeatures#isFfmActive()} instead,
 * which is the supported public entry point for this same information.
 */
public final class CelerisRuntime {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Runtime");
    private static final String COMPAT_MODE_PROPERTY = "celeris.compatMode";
    private static final String FFM_BACKEND_CLASS = "net.bichal.mods.celeris.core.memory.backend.FfmMemoryBackend";
    private static final String UNSAFE_BACKEND_CLASS = "net.bichal.mods.celeris.core.memory.backend.UnsafeMemoryBackend";
    /**
     * Off-heap backends in preference order: FFM (1.21.x jars: Java 21 with
     * --enable-preview; 26.x jars: Java 25), then Unsafe (any JDK, no flags). Heap is the final
     * pure-Java fallback when neither loads.
     */
    private static final String[] OFF_HEAP_BACKEND_CLASSES = {FFM_BACKEND_CLASS, UNSAFE_BACKEND_CLASS};

    private static volatile MemoryBackend backend;

    private CelerisRuntime() {
    }

    /**
     * Whether {@code -Dceleris.compatMode=true} asks for the pure-Java paths. It governs every engine
     * that has one: memory, SIMD math, compression and physics.
     */
    public static boolean isCompatModeForced() {
        return Boolean.getBoolean(COMPAT_MODE_PROPERTY);
    }

    /**
     * Whether the active {@link MemoryBackend} is the real FFM one, as
     * opposed to the {@link HeapMemoryBackend} compat fallback. Triggers
     * backend selection on first call, exactly like {@link #backend()}.
     *
     * <p>This is the method backing the public
     * {@code CelerisFeatures.isFfmActive()} -- prefer that entry point from
     * outside this package; this one stays here so the backend package
     * remains the single source of truth for the check.
     */
    @SuppressWarnings("resource")
    public static boolean isFfmActive() {
        return FFM_BACKEND_CLASS.equals(backend().getClass().getName());
    }

    /** Whether any off-heap backend (FFM or Unsafe) is active, as opposed to the heap fallback. */
    public static boolean isOffHeapActive() {
        return !(backend() instanceof HeapMemoryBackend);
    }

    public static MemoryBackend backend() {
        MemoryBackend existing = backend;
        if (existing != null) {
            return existing;
        }
        synchronized (CelerisRuntime.class) {
            if (backend == null) {
                backend = selectBackend();
            }
            return backend;
        }
    }

    private static MemoryBackend selectBackend() {
        if (isCompatModeForced()) {
            LOGGER.info("Celeris compat mode forced -- using the heap backend");
            return new HeapMemoryBackend();
        }
        LoadFailures failures = new LoadFailures();
        for (String className : OFF_HEAP_BACKEND_CLASSES) {
            try {
                MemoryBackend chosen = probe(className);
                if (failures.isEmpty()) {
                    LOGGER.info("Celeris {} backend active -- running at full performance", chosen.name());
                } else {
                    LOGGER.info("Celeris {} backend active (skipped: {})", chosen.name(), failures);
                }
                return chosen;
            } catch (Throwable t) {
                failures.add(className.substring(className.lastIndexOf('.') + 1), t);
            }
        }
        LOGGER.warn("Celeris off-heap backends unavailable ({}) -- falling back to pure-Java heap mode.", failures);
        return new HeapMemoryBackend();
    }

    /**
     * Instantiates a backend and performs one real allocate / write / read / free through it. That
     * <em>same</em> instance becomes the JVM-wide backend; one that fails is closed, with what it allocated.
     */
    private static MemoryBackend probe(String className) throws ReflectiveOperationException {
        MemoryBackend candidate = (MemoryBackend) Class.forName(className).getDeclaredConstructor().newInstance();
        try {
            long h = candidate.allocate(Long.BYTES, Long.BYTES);
            candidate.setLongRelease(h, 0, 0x5EEDL);
            long back = candidate.getLongAcquire(h, 0);
            candidate.free(h);
            if (back != 0x5EEDL) {
                throw new IllegalStateException("Probe round-trip mismatch: " + back);
            }
            return candidate;
        } catch (Throwable t) {
            try {
                candidate.close();
            } catch (Throwable closing) {
                t.addSuppressed(closing);
            }
            throw t;
        }
    }
}
