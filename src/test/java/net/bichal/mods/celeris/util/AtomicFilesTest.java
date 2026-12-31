package net.bichal.mods.celeris.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AtomicFilesTest {

    @TempDir
    Path directory;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private List<Path> files() throws IOException {
        try (var all = Files.walk(directory)) {
            return all.filter(Files::isRegularFile).toList();
        }
    }

    @Test
    void createsTheFileAndItsDirectoryAndReplacesIt() throws IOException {
        Path file = directory.resolve("a/b/settings.txt");
        AtomicFiles.write(file, bytes("a long first version"));
        AtomicFiles.write(file, bytes("second"));
        assertArrayEquals(bytes("second"), Files.readAllBytes(file));
        assertEquals(List.of(file), files());
    }

    @Test
    void aTemporaryNameAlreadyInUseBelongsToAnotherWriter() throws IOException {
        Path file = directory.resolve("settings");
        String prefix = "settings." + ProcessHandle.current().pid() + "-";
        AtomicFiles.write(file, channel -> {
            String name = files().get(0).getFileName().toString();
            long sequence = Long.parseLong(name.substring(prefix.length(), name.length() - 4));
            Path occupied = directory.resolve(prefix + (sequence + 1) + ".tmp");
            Files.writeString(occupied, "other writer");
            AtomicFiles.write(file, bytes("ours"));
            assertEquals("other writer", Files.readString(occupied));
            assertEquals("ours", Files.readString(file));
        });
    }

    @Test
    void takesContentInPieces() throws IOException {
        Path file = directory.resolve("pieces");
        AtomicFiles.write(file, channel -> {
            channel.write(ByteBuffer.wrap(bytes("one, ")));
            channel.write(ByteBuffer.wrap(bytes("two")));
        });
        assertArrayEquals(bytes("one, two"), Files.readAllBytes(file));
    }

    @Test
    void aFailureKeepsWhatWasThereAndLeavesNothingBehind() throws IOException {
        Path file = directory.resolve("kept");
        AtomicFiles.write(file, bytes("old"));
        assertThrows(IOException.class, () -> AtomicFiles.write(file, channel -> {
            channel.write(ByteBuffer.wrap(bytes("ne")));
            throw new IOException("no space left");
        }));
        assertArrayEquals(bytes("old"), Files.readAllBytes(file));
        assertEquals(List.of(file), files());
    }

    @Test
    void aLinkStaysOne() throws IOException {
        Path file = directory.resolve("real"), link = directory.resolve("link");
        AtomicFiles.write(file, bytes("old"));
        try {
            Files.createSymbolicLink(link, file);
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "no links here, as on Windows without the right to make them");
        }
        AtomicFiles.write(link, bytes("new"));
        assertTrue(Files.isSymbolicLink(link));
        assertArrayEquals(bytes("new"), Files.readAllBytes(file));
    }

    @Test
    void aRelativeLinkCanPrecedeItsTarget() throws IOException {
        Path link = directory.resolve("link");
        try {
            Files.createSymbolicLink(link, Path.of("subdir", "settings"));
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "no links here");
        }
        AtomicFiles.write(link, bytes("first"));
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("first", Files.readString(directory.resolve("subdir/settings")));
        Path loop = Files.createSymbolicLink(directory.resolve("loop"), Path.of("loop"));
        assertThrows(java.nio.file.FileSystemLoopException.class, () -> AtomicFiles.write(loop, bytes("no")));
        assertTrue(Files.isSymbolicLink(loop));
    }
}
