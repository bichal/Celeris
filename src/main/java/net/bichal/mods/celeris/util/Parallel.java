package net.bichal.mods.celeris.util;

import net.bichal.mods.celeris.physics.CelerisPhysics;
import net.bichal.mods.celeris.physics.ChunkWorkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A job split over Celeris's threads ({@link CelerisPhysics#workers()}), which every mod shares, with the calling thread working
 * alongside them. When they are busy with the jobs of others, or cannot start, the calling thread does all of it: who calls
 * this never has to ask.
 *
 * <p>The chunks do not depend on each other: each writes its own places of the caller's arrays, which the
 * caller reads once {@link #forEach} returns.
 */
public final class Parallel {

    private static final Logger LOGGER = LoggerFactory.getLogger("Celeris/Parallel");

    private static volatile boolean unavailable;

    private Parallel() {
    }

    /** Runs {@code task} for every chunk in {@code [0, chunks)} and returns when all are done. */
    public static void forEach(int chunks, ChunkWorkers.ChunkTask task) {
        // For one alone, waking a thread costs more than it saves.
        if (chunks > 1 && !unavailable) {
            ChunkWorkers workers = workers();
            if (workers != null && workers.threadCount() > 0 && workers.tryRun(task, chunks)) {
                return;
            }
        }
        for (int c = 0; c < chunks; c++) {
            task.run(c);
        }
    }

    private static ChunkWorkers workers() {
        try {
            return CelerisPhysics.workers();
        } catch (RuntimeException | Error e) {
            unavailable = true;
            LOGGER.info("The worker threads are not available: what is split over them runs on one thread", e);
            return null;
        }
    }
}
