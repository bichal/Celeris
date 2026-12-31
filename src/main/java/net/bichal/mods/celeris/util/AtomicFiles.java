package net.bichal.mods.celeris.util;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Writes a file through a temporary one that is then moved into place, so a crash, a full disk or a second game
 * starting at the same moment never leaves half of it behind.
 */
public final class AtomicFiles {

    private static final AtomicLong WRITES = new AtomicLong();
    private static final boolean WINDOWS = File.separatorChar == '\\';
    private static final int ATTEMPTS = 32;

    private AtomicFiles() {
    }

    /** What puts the content in the new file. */
    @FunctionalInterface
    public interface Content {
        void writeTo(FileChannel file) throws IOException;
    }

    /** Creates or replaces {@code target}, or the file it links to, and its directory if there is none. Any thread. */
    public static void write(Path target, byte[] content) throws IOException {
        write(target, file -> {
            ByteBuffer left = ByteBuffer.wrap(content);
            while (left.hasRemaining()) {
                file.write(left);
            }
        });
    }

    /** {@link #write(Path, byte[])} for content that is not in one array. */
    public static void write(Path target, Content content) throws IOException {
        Path file = target.toAbsolutePath();
        // The link stays one: settings may be shared through it, before there are any too.
        for (int links = 0; Files.isSymbolicLink(file); links++) {
            if (links == 40) {
                throw new FileSystemLoopException(target.toString());
            }
            file = file.resolveSibling(Files.readSymbolicLink(file));
        }
        Files.createDirectories(file.getParent());
        // Not createTempFile: its files, and so the final one, are readable by their owner only.
        // Two JVMs can have the same pid in separate containers sharing a game directory.
        Path tmp;
        FileChannel channel;
        while (true) {
            tmp = file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid()
                    + "-" + WRITES.incrementAndGet() + ".tmp");
            try {
                channel = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);
                break;
            } catch (FileAlreadyExistsException occupied) {
                // Leave another writer's file (or a link) alone.
            }
        }
        try {
            try (FileChannel out = channel) {
                content.writeTo(out);
            }
            replace(tmp, file);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Windows refuses to replace a file while anybody has it open, be it another thread that replaces it as well or a virus scanner.
     * That is over in some milliseconds; a file that may not be written at all fails after about a second of trying.
     */
    private static void replace(Path tmp, Path file) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            } catch (AccessDeniedException e) {
                if (!WINDOWS || attempt == ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(1, 2 + 2 * attempt)); // not all of them at once again
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}
