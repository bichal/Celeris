package net.bichal.mods.celeris.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Unpacks the native libraries bundled in the jar of Celeris, or of a mod that
 * uses it, ({@code natives/<os>-<arch>/<file>}) to a file the JVM can load.
 *
 * <p>Libraries go to a per-user cache directory named after the SHA-256 of
 * their bytes, so every later launch reuses the same file instead of writing
 * a fresh copy to the temp directory (a loaded DLL cannot be deleted on exit
 * on Windows, so per-launch copies used to pile up there). A cached file is
 * reused only if its bytes match the jar's exactly; new files are written to
 * a temporary name and moved into place, so a crash or a second game starting
 * at the same moment never leaves a half-written library behind. If the cache
 * directory is not writable, the library falls back to a private temporary
 * directory, as before.
 */
public final class NativeLibraries {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Natives");
    // Two mod loaders can resolve the same resource name to different bytes.
    private static final ClassValue<ConcurrentHashMap<String, Library>> EXTRACTED = new ClassValue<>() {
        @Override
        protected ConcurrentHashMap<String, Library> computeValue(Class<?> owner) {
            return new ConcurrentHashMap<>();
        }
    };

    private static final class Library {
        final ReentrantLock loading = new ReentrantLock();
        volatile Path path;
    }

    private NativeLibraries() {
    }

    /**
     * {@code "<os>-<arch>"} as used in the jar ({@code linux-x86_64}, {@code windows-aarch64}, ...), or {@code null}
     * where no such library would load: a 32-bit CPU, or Android, whose launchers run the game on a C library of its own.
     */
    public static String platform() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String cpu;
        if (arch.equals("amd64") || arch.equals("x86_64")) {
            cpu = "x86_64";
        } else if (arch.equals("aarch64") || arch.equals("arm64")) {
            cpu = "aarch64";
        } else {
            return null;
        }
        if (isWindows()) {
            return "windows-" + cpu;
        }
        if (isMac()) {
            return "macos-" + cpu;
        }
        return isAndroid() ? null : "linux-" + cpu;
    }

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("win");
    }

    public static boolean isMac() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") || os.equals("darwin");
    }

    /** Whether this JVM runs on Android: a Linux kernel with Android's own userland. */
    private static boolean isAndroid() {
        return System.getenv("ANDROID_ROOT") != null || Files.exists(Path.of("/system/build.prop"));
    }

    /**
     * Path of {@code natives/<platform>/<fileName>} from the jar of {@code owner}, unpacked once per JVM.
     *
     * @param owner any class of the mod whose library it is
     * @param fileName its name in the jar, normally {@link System#mapLibraryName}'s
     * @throws IllegalStateException if this platform has no such library
     * @throws UncheckedIOException if it cannot be written anywhere
     */
    public static Path extract(Class<?> owner, String fileName) {
        var cache = EXTRACTED.get(owner);
        Library library = cache.computeIfAbsent(fileName, key -> new Library());
        Path path = library.path;
        if (path != null) return path;
        library.loading.lock();
        try {
            if (library.path == null) library.path = unpack(owner, fileName);
            return library.path;
        } catch (RuntimeException | Error failure) {
            cache.remove(fileName, library);
            throw failure;
        } finally {
            library.loading.unlock();
        }
    }

    private static Path unpack(Class<?> owner, String fileName) {
        String platform = platform();
        if (platform == null) {
            throw new IllegalStateException("no native libraries for " + System.getProperty("os.name") + " on "
                    + System.getProperty("os.arch") + (isAndroid() ? " (Android)" : ""));
        }
        String resource = "natives/" + platform + "/" + fileName;
        return extract(owner, resource, fileName, cacheRoots());
    }

    /** Extraction itself, with the cache roots passed in (tests use a temporary one). */
    static Path extract(Class<?> owner, String resource, String fileName, List<Path> cacheRoots) {
        byte[] bytes = readResource(owner, resource);
        String hash = sha256(bytes).substring(0, 16);
        IOException failure = null;
        for (Path root : cacheRoots) {
            try {
                return materialize(root.resolve(hash), fileName, bytes);
            } catch (IOException | SecurityException e) {
                failure = e instanceof IOException io ? io : new IOException(e);
            }
        }
        try {
            Path dir = Files.createTempDirectory("celeris-natives-");
            dir.toFile().deleteOnExit();
            Path target = dir.resolve(fileName);
            target.toFile().deleteOnExit();
            Files.write(target, bytes);
            LOGGER.debug("Native cache unavailable ({}), using {}", failure, target);
            return target;
        } catch (IOException e) {
            if (failure != null) {
                e.addSuppressed(failure);
            }
            throw new UncheckedIOException("could not unpack " + resource, e);
        }
    }

    private static Path materialize(Path dir, String fileName, byte[] bytes) throws IOException {
        Path target = dir.resolve(fileName);
        if (Files.isSymbolicLink(target)) {
            throw new IOException("Linked native cache file: " + target);
        }
        if (matches(target, bytes)) {
            return target;
        }
        try {
            AtomicFiles.write(target, bytes);
        } catch (IOException e) {
            // Windows refuses to replace a DLL another running game has loaded;
            // if that file is already the right one, it is the one to use.
            if (matches(target, bytes)) {
                return target;
            }
            throw e;
        }
        if (!matches(target, bytes)) {
            throw new IOException("Unpacked library does not match the jar: " + target);
        }
        return target;
    }

    private static boolean matches(Path file, byte[] expected) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) != expected.length) {
                return false;
            }
            try (InputStream in = Files.newInputStream(file)) {
                byte[] block = new byte[Math.min(expected.length, 64 << 10)];
                for (int at = 0; at < expected.length; ) {
                    int n = Math.min(expected.length - at, block.length);
                    if (in.readNBytes(block, 0, n) != n || !Arrays.equals(expected, at, at + n, block, 0, n)) {
                        return false;
                    }
                    at += n;
                }
                return in.read() == -1;
            }
        } catch (IOException e) {
            return false;
        }
    }

    private static byte[] readResource(Class<?> owner, String resource) {
        try (InputStream in = owner.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Bundled native library not found: " + resource
                        + " (this platform may not be supported, or the jar was built without it)");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed reading bundled native library " + resource, e);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every JDK ships SHA-256
        }
    }

    /** Per-user cache locations, most specific first. */
    private static List<Path> cacheRoots() {
        List<Path> roots = new ArrayList<>(1);
        String home = System.getProperty("user.home");
        if (isWindows()) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null && !local.isBlank()) {
                roots.add(Path.of(local, "Celeris", "natives"));
            }
        } else if (isMac()) {
            if (home != null && !home.isBlank()) {
                roots.add(Path.of(home, "Library", "Caches", "Celeris", "natives"));
            }
        } else {
            String xdg = System.getenv("XDG_CACHE_HOME");
            if (xdg != null && !xdg.isBlank() && Path.of(xdg).isAbsolute()) {
                roots.add(Path.of(xdg, "celeris", "natives"));
            } else if (home != null && !home.isBlank()) {
                roots.add(Path.of(home, ".cache", "celeris", "natives"));
            }
        }
        return roots;
    }
}
