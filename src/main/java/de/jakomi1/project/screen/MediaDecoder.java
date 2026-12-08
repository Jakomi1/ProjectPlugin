package de.jakomi1.project.screen;

/**
 * Decodes a {@link ScreenSource} into {@link ScreenFrame}s and audio frames.
 * <p>
 * Implementations run on their own background threads and push their output into
 * the owning {@link MediaSource}. They must never touch the Bukkit world.
 */
public interface MediaDecoder extends AutoCloseable {

    /**
     * Starts decoding. This method must return quickly and may not block on the
     * actual media.
     */
    void start();

    /**
     * Stops decoding and releases all resources (processes, threads, streams).
     */
    void stop();

    boolean isRunning();

    String lastError();

    @Override
    default void close() {
        stop();
    }
}
