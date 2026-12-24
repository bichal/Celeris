package net.bichal.mods.celeris.framework.network;

/** A progress computed from the game time it started at, for work that takes a known number of ticks. */
public final class ProgressSimulator {

    private long startGameTime;
    private long durationTicks;
    private boolean running;

    /** A start in the past, before the world's own if need be, resumes work already part done. */
    public void start(long currentGameTime, long durationInTicks) {
        this.startGameTime = currentGameTime;
        this.durationTicks = Math.max(1L, durationInTicks);
        this.running = true;
    }

    public void stop() {
        this.running = false;
    }

    public boolean isRunning() {
        return running;
    }

    /** 0 when it is not running, 1 once its ticks have passed. */
    public float progress(long currentGameTime) {
        if (!running) {
            return 0.0f;
        }
        long elapsed = currentGameTime - startGameTime;
        if (elapsed >= durationTicks) {
            return 1.0f;
        }
        if (elapsed <= 0L) {
            return 0.0f;
        }
        return (float) elapsed / (float) durationTicks;
    }
}
