import net.bichal.mods.celeris.util.AtomicFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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

    @Test
    void aLinkStaysOne() throws IOException {
        Path shared = Files.write(dir.resolve("shared.properties"), new byte[] {1});
        Path link = dir.resolve("link.properties");
        try {
            Files.createSymbolicLink(link, shared);
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "no symbolic links here: " + e); // Windows without the privilege
        }
        AtomicFiles.write(link, new byte[] {2});
        assertTrue(Files.isSymbolicLink(link));
        assertArrayEquals(new byte[] {2}, Files.readAllBytes(shared));
    }

    @Test
    void threadsDoNotShareTheTemporaryFile() throws Exception {
        Path file = dir.resolve("contended");
        ExecutorService threads = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Void>> writes = new ArrayList<>();
            for (int i = 0; i < 400; i++) {
                byte[] content = new byte[50_000];
                Arrays.fill(content, (byte) i);
                writes.add(() -> {
                    AtomicFiles.write(file, content);
                    return null;
                });
            }
            for (Future<Void> write : threads.invokeAll(writes)) {
                write.get();
            }
        } finally {
            threads.shutdown();
        }
        byte[] last = Files.readAllBytes(file);
        assertEquals(50_000, last.length);
        for (byte b : last) {
            assertEquals(last[0], b);
        }
        assertEquals(List.of(file), list(dir));
    }

    private static List<Path> list(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.toList();
        }
    }
}
