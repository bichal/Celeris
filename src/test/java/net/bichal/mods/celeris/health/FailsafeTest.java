package net.bichal.mods.celeris.health;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailsafeTest {

    private enum Part implements Failsafe.Part {
        LIGHTS("Lights"), SOUNDS("Sounds"), BROKEN("Broken");

        private final String type;
        private int checks;

        Part(String type) {
            this.type = type;
        }

        @Override
        public String check() {
            checks++;
            return this == BROKEN ? "it is broken" : null;
        }

        @Override
        public boolean owns(String simpleClassName) {
            return simpleClassName.equals(type);
        }
    }

    /** What a stack would have. */
    private static RuntimeException in(String... classes) {
        RuntimeException e = new RuntimeException("with the player's folder in it");
        e.setStackTrace(java.util.Arrays.stream(classes).map(name -> new StackTraceElement(name, "run", "X.java", 7)).toArray(StackTraceElement[]::new));
        return e;
    }

    private final Failsafe<Part> safe = new Failsafe<>("mymod", "My Mod", "my.mod.", "my.mod.health.", Part.class);

    @Test
    void aPartIsTriedOnceAndStaysOff() {
        int before = Part.BROKEN.checks;
        assertFalse(safe.failed(Part.BROKEN), "not tried yet");
        assertFalse(safe.ok(Part.BROKEN));
        assertFalse(safe.guard(Part.BROKEN, () -> {
            throw new AssertionError("it is off");
        }));
        assertEquals("else", safe.guard(Part.BROKEN, () -> "it", "else"));
        assertEquals(before + 1, Part.BROKEN.checks);
        assertEquals(List.of(new Failsafe.Failure<>(Part.BROKEN, "it is broken", false)), safe.failures());
        assertFalse(safe.changed(), "nothing was made with it");
    }

    @Test
    void whatThrowsTurnsOffTheOneWhoseCodeItWas() {
        assertTrue(safe.guard(Part.LIGHTS, () -> { }));
        assertFalse(safe.guard(Part.LIGHTS, () -> {
            throw in("java.util.Objects", "my.mod.audio.Sounds$Player", "my.mod.Lights");
        }));
        assertTrue(safe.ok(Part.LIGHTS));
        assertTrue(safe.failed(Part.SOUNDS));
        assertEquals("it stopped working: RuntimeException at audio.Sounds$Player.run:7", safe.failures().get(0).why());
        assertTrue(safe.changed());
        safe.taken();
        assertFalse(safe.changed());
        assertFalse(safe.guard(Part.LIGHTS, () -> {
            throw in("my.mod.health.Guard", "other.Thing");
        }));
        assertTrue(safe.failed(Part.LIGHTS), "nobody else's: that of the one that ran");
    }

    @Test
    void whatIsTriedAgainIsOnIfItWorks() {
        safe.report(Part.LIGHTS, "gave up", null);
        assertFalse(safe.ok(Part.LIGHTS));
        boolean[] forgotten = new boolean[1];
        assertTrue(safe.retry(Part.LIGHTS, () -> forgotten[0] = true));
        assertTrue(forgotten[0]);
        assertTrue(safe.ok(Part.LIGHTS));
        assertTrue(safe.changed());
        assertFalse(safe.retry(Part.BROKEN, () -> { }));
    }

    private static final String REPORT = """
            ---- Minecraft Crash Report ----
            Description: Rendering overlay

            java.lang.NullPointerException: x
            \tat java.base/java.util.Objects.requireNonNull(Objects.java:233)
            \tat TRANSFORMER/mymod@0.5.0/my.mod.audio.Sounds$Player.tick(Sounds.java:400)
            """;

    @Test
    void aReportSaysWhoCrashedAndItStaysOffUntilForgivenOrAnotherVersion(@TempDir Path game) throws IOException {
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Path old = Files.writeString(reports.resolve("crash-1.txt"), REPORT);
        Files.setLastModifiedTime(old, FileTime.fromMillis(1_000_000));
        assertEquals(Map.of(), crashes().read(game, "1"), "from before the mod was there");
        Files.setLastModifiedTime(Files.writeString(reports.resolve("crash-2.txt"), REPORT), FileTime.fromMillis(2_000_000));
        assertEquals(Map.of(Part.SOUNDS, "crash-2.txt"), crashes().read(game, "1"));
        CrashReports<Part> again = crashes();
        assertEquals(Map.of(Part.SOUNDS, "crash-2.txt"), again.read(game, "1"));
        again.forgive(Part.SOUNDS);
        assertEquals(Map.of(), crashes().read(game, "1"));
        Files.setLastModifiedTime(Files.writeString(reports.resolve("crash-3.txt"), REPORT), FileTime.fromMillis(3_000_000));
        assertEquals(Map.of(Part.SOUNDS, "crash-3.txt"), crashes().read(game, "1"));
        assertEquals(Map.of(), crashes().read(game, "2"));
    }

    private static CrashReports<Part> crashes() {
        return new CrashReports<>("mymod", "My Mod", "my.mod.", Part.values());
    }

    @Test
    void aCrashFarFromTheModIsNotItsFault() {
        assertEquals(Part.SOUNDS, safe.blame(REPORT));
        assertNull(safe.blame("\nDescription: x\n\nx\n" + "\tat other.Thing.run(Thing.java:1)\n".repeat(12) + "\tat my.mod.Lights.run(Lights.java:1)\n"));
    }

    @Test
    void aFailureDuringCleanupWins() {
        safe.report(Part.LIGHTS, "first", null);
        assertFalse(safe.retry(Part.LIGHTS, () -> {
            assertFalse(safe.guard(Part.LIGHTS, () -> { }));
            safe.report(Part.LIGHTS, "again", null);
        }));
        assertEquals("again", safe.failures().get(0).why());
        assertFalse(safe.ok(Part.LIGHTS));
    }

    @Test
    void aCycleOfCausesEndsAndGuardsAreNotBlamed() {
        RuntimeException a = in("my.mod.health.Sounds"), b = in("other.X");
        a.initCause(b);
        b.initCause(a);
        safe.fail(Part.LIGHTS, "cycle", a);
        assertTrue(safe.failed(Part.LIGHTS));
        assertFalse(safe.failed(Part.SOUNDS));
    }

    @Test
    void aNewCauseGetsEightFramesAndVmNamesCanUseSlashes() {
        assertEquals(Part.LIGHTS, safe.blame("at other.X.x()\n".repeat(9)
                + "Caused by: X\nat my.mod.v2.render.Lights$A.tick(X.java:1)"));
        assertEquals(Part.SOUNDS, safe.blame("\nJava frames:\nJ 42 my/mod/audio/Sounds.play()V"));
        assertEquals(Part.SOUNDS, safe.blame("\nJava frames:\nj  my.mod.audio.Sounds::play()V"));
    }

    @Test
    void unchangedHistoryIsNotRewrittenAndUpgradesSkipOldCrashes(@TempDir Path game) throws IOException {
        crashes().read(game, "1");
        Path history = game.resolve("config/mymod-crashes.properties");
        FileTime stamp = Files.getLastModifiedTime(Files.setLastModifiedTime(history, FileTime.fromMillis(1234000)));
        crashes().read(game, "1");
        assertEquals(stamp, Files.getLastModifiedTime(history));
        Path reports = Files.createDirectories(game.resolve("crash-reports"));
        Files.writeString(reports.resolve("crash-old.txt"), REPORT);
        assertEquals(Map.of(), crashes().read(game, "2"));
        assertEquals(Map.of(), crashes().read(game, "2"));
        Files.writeString(history, "version=2\nseen=broken\nLIGHTS=old.txt\n");
        assertEquals(Map.of(Part.LIGHTS, "old.txt"), crashes().read(game, "2"));
    }
}
