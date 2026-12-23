package net.bichal.mods.celeris.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Writes a file through a temporary one that is then moved into place, so a crash, a full disk or a second game
 * starting at the same moment never leaves half of it behind.
 */
public final class AtomicFiles {

    private AtomicFiles() {
    }

    /** Creates or replaces {@code target}, and its directory if there is none. */
    public static void write(Path target, byte[] content) throws IOException {
        Path file = target.toAbsolutePath();
        Files.createDirectories(file.getParent());
        // Not createTempFile: its files, and so the final one, are readable by their owner only.
        Path tmp = file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try {
            Files.write(tmp, content);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
