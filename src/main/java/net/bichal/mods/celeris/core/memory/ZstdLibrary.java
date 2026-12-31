package net.bichal.mods.celeris.core.memory;

import net.bichal.mods.celeris.util.NativeLibraries;

import java.lang.ref.Cleaner;
import java.nio.file.Path;

/** Where the bundled libzstd (with Celeris's JNI entry points) lives on disk, for both bindings. */
final class ZstdLibrary {

    private ZstdLibrary() {
    }

    private static final class Cleaning {
        static final Cleaner CLEANER = Cleaner.create();
    }

    static Cleaner.Cleanable register(Object owner, Runnable state) {
        return Cleaning.CLEANER.register(owner, state);
    }

    static final class Jni {
        static {
            System.load(path().toAbsolutePath().toString());
        }

        static void load() {
        }
    }

    /** Names inside the jar, as set by [natives.zstd] in mod.stonecutter.properties.toml. */
    static String fileName() {
        if (NativeLibraries.isWindows()) {
            return "libzstd.dll";
        }
        if (NativeLibraries.isMac()) {
            return "libzstd.dylib";
        }
        return "libzstd.so.1";
    }

    private static final class Extracted {
        static final Path PATH = NativeLibraries.extract(ZstdLibrary.class, fileName());
    }

    static Path path() {
        return Extracted.PATH;
    }
}
