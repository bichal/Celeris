package net.bichal.mods.celeris.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Writes a file through a temporary one that is then moved into place, so a crash, a full disk or a second game
 * starting at the same moment never leaves half of it behind.
 */
public final class AtomicFiles {

    private static final AtomicLong WRITES = new AtomicLong();

    private AtomicFiles() {
    }

    /** Creates or replaces {@code target}, or the file it links to, and its directory if there is none. Any thread. */
    public static void write(Path target, byte[] content) throws IOException {
        Path file = target.toAbsolutePath();
        if (Files.isSymbolicLink(file) && Files.exists(file)) {
            file = file.toRealPath(); // the link stays one: settings may be shared through it
        }
        Files.createDirectories(file.getParent());
        // Not createTempFile: its files, and so the final one, are readable by their owner only.
        Path tmp = file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid()
                + "-" + WRITES.incrementAndGet() + ".tmp");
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
