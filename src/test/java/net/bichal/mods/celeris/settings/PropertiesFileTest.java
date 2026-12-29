//? if fabric {
/*package net.bichal.mods.celeris.settings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertiesFileTest {

    private enum Shape {ROUND, SQUARE}

    @TempDir
    Path dir;

    private SettingsFile file;
    private Setting<Integer> speed;
    private Setting<Boolean> loud;
    private Setting<String> name;
    private Setting<Shape> shape;

    private Path open(String text) throws IOException {
        Path path = dir.resolve("mymod.properties");
        if (text != null) {
            Files.writeString(path, text);
        }
        file = new PropertiesFile(path, "My Mod");
        speed = file.integer("engine.speed", 4, 0, 8, "How fast.\nReally.");
        loud = file.bool("engine.loud", true, "Whether.");
        name = file.string("name", "none", "Its name.");
        shape = file.choice("shape", Shape.ROUND, "Its shape.");
        file.complete();
        return path;
    }

    @Test
    void theFirstTimeItIsWrittenWithTheDefaults() throws IOException {
        assertEquals("""
                # My Mod settings. Read at startup: restart after editing this file.

                # How fast.
                # Really.
                engine.speed=4

                # Whether.
                engine.loud=true

                # Its name.
                name=none

                # Its shape.
                shape=round
                """, Files.readString(open(null)));
        assertEquals(List.of(speed, loud, name, shape), file.settings());
        assertEquals("speed", speed.name());
    }

    @Test
    void whatIsSetIsThereTheNextTime() throws IOException {
        open(null);
        speed.set(7);
        loud.set(false);
        name.set("Señor C:\\new");
        shape.set(Shape.SQUARE);
        file.save();
        open(null);
        assertEquals(7, file.get(speed));
        assertFalse(file.atStartup(loud));
        assertEquals("Señor C:\\new", name.get());
        assertEquals(Shape.SQUARE, shape.get());
        assertEquals(4, speed.getDefault());
    }

    @Test
    void whatMakesNoSenseIsTheDefaultAndTheRestStays() throws IOException {
        Path path = open("engine.speed=9\nengine.loud=maybe\nshape=SQUARE\n");
        assertEquals(4, speed.get());
        assertTrue(loud.get());
        assertEquals(Shape.SQUARE, shape.get());
        assertTrue(Files.readString(path).contains("name=none"), "one that was missing is added");
    }

    @Test
    void aFileThatCannotBeReadIsKept() throws IOException {
        String broken = "name=C:\\users\\me\n";
        Path path = open(broken);
        assertEquals("none", name.get());
        assertEquals(broken, Files.readString(dir.resolve("mymod.properties.unreadable")));
        assertTrue(Files.readString(path).contains("name=none"));
    }

    @Test
    void aFileThatCanNeitherBeReadNorMovedStaysAsItIs() throws IOException {
        Files.createDirectories(dir.resolve("mymod.properties.unreadable/taken"));
        String broken = "name=C:\\users\\me\n";
        Path path = open(broken);
        file.save();
        assertEquals(broken, Files.readString(path));
    }

    @Test
    void aModHasOneFile() {
        SettingsFile.of("twofiles", SettingsFile.Side.CLIENT, "Two Files");
        assertThrows(IllegalStateException.class, () -> SettingsFile.of("twofiles", SettingsFile.Side.COMMON, "Two Files"));
    }

    @Test
    void withoutAPlaceThereAreOnlyDefaults() {
        SettingsFile none = new PropertiesFile((Path) null, "My Mod");
        Setting<Boolean> on = none.bool("on", true, "On.");
        none.complete();
        on.set(false);
        none.save();
        assertFalse(none.get(on));
    }
}
*///?}
