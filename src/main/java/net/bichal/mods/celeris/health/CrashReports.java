package net.bichal.mods.celeris.health;

import net.bichal.mods.celeris.util.AtomicFiles;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whose fault the last crash was: the game's reports, and those of Java itself when a driver or a native library took it down,
 * say where it was. A mod is to blame only if it is among the first few places. What is found is remembered in
 * {@code config/<mod>-crashes.properties}, until the player turns the part on again or the mod is another version.
 */
final class CrashReports<P extends Enum<P> & Failsafe.Part> {

    /** Lines of a stack that count, and what is read of a report. */
    private static final int FRAMES = 8, BYTES = 256 << 10;

    private final String mod, name;
    private final Pattern frame;
    private final P[] parts;
    private final Properties known = new Properties();
    private Path file;

    CrashReports(String mod, String name, String root, P[] parts) {
        this.mod = mod;
        this.name = name;
        this.frame = Pattern.compile(Pattern.quote(root) + "(?:[a-z]+\\.)*(\\w+)");
        this.parts = parts;
    }

    /** The parts that stay off, each with the name of the report: those of before, and those of the reports since then. */
    Map<P, String> read(Path game, String version) throws IOException {
        file = game.resolve("config").resolve(mod + "-crashes.properties");
        if (Files.exists(file)) {
            try (var in = Files.newInputStream(file)) {
                known.load(in);
            }
        }
        if (!version.equals(known.getProperty("version", version))) {
            // Another version: what was wrong may not be any more.
            for (P part : parts) {
                known.remove(part.name());
            }
        }
        known.setProperty("version", version);
        long seen = Long.parseLong(known.getProperty("seen", "0")), newest = seen;
        List<Path> reports = new ArrayList<>(list(game.resolve("crash-reports"), "crash-*.txt"));
        reports.addAll(list(game, "hs_err_pid*.log"));
        for (Path report : reports) {
            long time = Files.getLastModifiedTime(report).toMillis();
            // The first time there is nothing to compare with: an old report may be of another version.
            if (time > seen && seen > 0) {
                P part = blame(read(report, BYTES));
                if (part != null) {
                    known.setProperty(part.name(), report.getFileName().toString());
                }
            }
            newest = Math.max(newest, time);
        }
        known.setProperty("seen", Long.toString(Math.max(newest, 1)));
        Map<P, String> off = new LinkedHashMap<>();
        for (P part : parts) {
            if (known.containsKey(part.name())) {
                off.put(part, known.getProperty(part.name()));
            }
        }
        trySave();
        return off;
    }

    void forgive(P part) {
        if (known.remove(part.name()) != null) {
            trySave();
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
        Files.createDirectories(file.getParent());
        AtomicFiles.write(file, out.toByteArray()); // whole or not at all, as the game may be about to crash again
    }

    private static List<Path> list(Path directory, String glob) throws IOException {
        List<Path> found = new ArrayList<>();
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, glob)) {
                files.forEach(found::add);
            }
        }
        return found;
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
        for (String line : report.substring(Math.max(from, 0)).split("\n")) {
            String place = line.strip();
            if (place.startsWith("Caused by:")) {
                frames = 0;
            } else if (place.startsWith("A detailed walkthrough")) {
                return null;
            }
            if (!place.startsWith("at ") && !place.matches("[jJvV] .*")) {
                continue;
            }
            if (++frames > FRAMES) {
                continue;
            }
            Matcher ours = frame.matcher(place);
            if (ours.find()) {
                P part = Failsafe.owner(parts, ours.group(1));
                if (part != null) {
                    return part;
                }
            }
        }
        return null;
    }
}
