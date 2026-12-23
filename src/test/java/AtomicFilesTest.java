import net.bichal.mods.celeris.util.AtomicFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AtomicFilesTest {

    @TempDir
    Path dir;

    @Test
    void createsAndReplaces() throws IOException {
        Path file = dir.resolve("config/some.properties");
        AtomicFiles.write(file, new byte[] {1, 2, 3});
        AtomicFiles.write(file, new byte[] {4});
        assertArrayEquals(new byte[] {4}, Files.readAllBytes(file));
        assertEquals(List.of(file), list(file.getParent()), "no temporary file left behind");
    }

    @Test
    void aFailureLeavesTheOldFile() throws IOException {
        Path taken = Files.createDirectories(dir.resolve("taken"));
        Files.write(taken.resolve("inside"), new byte[] {1});
        assertThrows(IOException.class, () -> AtomicFiles.write(taken, new byte[] {2}));
        assertEquals(List.of(taken), list(dir));
        assertArrayEquals(new byte[] {1}, Files.readAllBytes(taken.resolve("inside")));
    }

    private static List<Path> list(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.toList();
        }
    }
}
