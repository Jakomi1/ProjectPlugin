package de.jakomi1.project.screen;

import java.util.List;

/**
 * Snapshot of the playback runtime state of a screen.
 */
public record PlaybackSnapshot(
        String mode,
        String current,
        String next,
        String controller,
        String reason,
        long remainingMillis,
        boolean paused,
        boolean repeat,
        List<String> queue,
        List<String> history
) {
    public static PlaybackSnapshot direct(String reason) {
        return new PlaybackSnapshot("direct", "direct source", "automatic",
                "screen", reason, -1, false, false, List.of(), List.of());
    }
}
