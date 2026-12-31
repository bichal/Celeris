package net.bichal.mods.celeris.health;

import net.bichal.mods.celeris.util.AtomicFiles;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Whose fault the last crash was: the game's reports, and those of Java itself when a driver or a native library took it down,
 * say where it was. A mod is to blame only if it is among the first few places. What is found is remembered in
 * {@code config/<mod>-crashes.properties}, until the player turns the part on again or the mod is another version.
 */
final class CrashReports<P extends Enum<P> & Failsafe.Part> {

    /** Lines of a stack that count, and what is read of a report. */
    private static final int FRAMES = 8, BYTES = 256 << 10;

    private final String mod, name;
    private final String root;
    private final ReentrantLock writes = new ReentrantLock();
    private final P[] parts;
    private Properties known = new Properties();
    private Path file;

    CrashReports(String mod, String name, String root, P[] parts) {
        this.mod = mod;
        this.name = name;
        this.root = root;
        this.parts = parts;
    }

    /** The parts that stay off, each with the name of the report: those of before, and those of the reports since then. */
    Map<P, String> read(Path game, String version) throws IOException {
        writes.lock();
        try {
            return load(game, version);
        } finally {
            writes.unlock();
        }
    }

    private Map<P, String> load(Path game, String version) throws IOException {
        file = game.resolve("config").resolve(mod + "-crashes.properties");
        known = new Properties();
        long seen = 0;
        if (Files.exists(file)) {
            try (var in = Files.newInputStream(file)) {
                known.load(in);
                seen = Math.max(0, Long.parseLong(known.getProperty("seen", "0")));
            } catch (IllegalArgumentException malformed) {
                LoggerFactory.getLogger(name + "/Health").warn("Invalid crash history {}", file, malformed);
            }
        }
        String previous = known.getProperty("version", "");
        boolean upgrade = !previous.isEmpty() && !version.isEmpty() && !version.equals(previous);
        if (upgrade) {
            known.clear();
            seen = 0; // Even unseen reports are from the previous version.
        }
        long newest = scan(game.resolve("crash-reports"), "crash-*.txt", seen);
        newest = Math.max(newest, scan(game, "hs_err_pid*.log", seen));
        boolean changed = seen == 0 || newest > seen || (!version.isEmpty() && !version.equals(previous));
        if (!version.isEmpty()) known.setProperty("version", version);
        known.setProperty("seen", Long.toString(Math.max(newest, 1)));
        Map<P, String> off = new LinkedHashMap<>();
        for (P part : parts) {
            if (known.containsKey(part.name())) {
                off.put(part, known.getProperty(part.name()));
            }
        }
        if (changed) trySave();
        return off;
    }

    void forgive(P part) {
        writes.lock();
        try {
            if (known.remove(part.name()) != null) trySave();
        } finally {
            writes.unlock();
        }
    }

    /** What is known counts for this run even if it cannot be kept. */
    private void trySave() {
        try {
            save();
        } catch (IOException e) {
            LoggerFactory.getLogger(name + "/Health").warn("{} could not be written", file, e);
        }
    }

    private void save() throws IOException {
        var out = new ByteArrayOutputStream();
        known.store(out, "What crashed the game and stays off until it is turned on in " + name + "'s settings");
        AtomicFiles.write(file, out.toByteArray()); // whole or not at all, as the game may be about to crash again
    }

    private long scan(Path directory, String glob, long seen) {
        long newest = seen;
        if (!Files.isDirectory(directory)) return newest;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, glob)) {
            for (Path report : files) {
                try {
                    long time = Files.getLastModifiedTime(report).toMillis();
                    if (seen > 0 && time > seen && Files.isRegularFile(report)) {
                        P part = blame(read(report, BYTES));
                        if (part != null) known.setProperty(part.name(), report.getFileName().toString());
                    }
                    newest = Math.max(newest, time);
                } catch (IOException ignored) {
                    // One missing report must not turn the other parts back on.
                }
            }
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            LoggerFactory.getLogger(name + "/Health").debug("Cannot list {}", directory, e);
        }
        return newest;
    }

    private static String read(Path report, int most) throws IOException {
        try (var in = Files.newInputStream(report)) {
            return new String(in.readNBytes(most), StandardCharsets.UTF_8);
        }
    }

    /** The part that a report's stack is in, or null when it is of none. */
    P blame(String report) {
        // Java's own reports list first where the native code was, then what of Java had called it.
        int from = Math.max(report.indexOf("\nJava frames:"), report.indexOf("\nDescription:"));
        int frames = 0;
        for (int next = Math.max(from, 0); next < report.length(); ) {
            int newline = report.indexOf('\n', next);
            String place = report.substring(next, newline < 0 ? report.length() : newline).strip();
            next = newline < 0 ? report.length() : newline + 1;
            if (place.startsWith("Caused by:")) {
                frames = 0;
            } else if (place.startsWith("A detailed walkthrough")) {
                return null;
            }
            boolean java = place.startsWith("at ");
            if (!java && !(place.length() > 2 && place.charAt(1) == ' ' && "jJvV".indexOf(place.charAt(0)) >= 0)) {
                continue;
            }
            if (++frames > FRAMES) {
                continue;
            }
            // HotSpot can print internal names with slashes.
            if (!java) place = place.replace('/', '.');
            int start = place.indexOf(root);
            if (start < 0) continue;
            int end = place.indexOf('(', start);
            if (end < 0) end = place.length();
            int method = place.indexOf("::", start);
            if (method < 0 || method > end) method = place.lastIndexOf('.', end - 1);
            if (method < start + root.length()) continue;
            P part = Failsafe.owner(parts, place.substring(place.lastIndexOf('.', method - 1) + 1, method));
            if (part != null) return part;
        }
        return null;
    }
}
