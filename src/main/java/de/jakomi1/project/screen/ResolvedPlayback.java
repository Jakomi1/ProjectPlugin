package de.jakomi1.project.screen;

/**
 * Result of resolving a {@link PlaybackItem} into something concrete which can be
 * displayed. Either a {@link #source()} is played, or a {@link #message()} is shown.
 */
public record ResolvedPlayback(
        ScreenSource source,
        String message,
        long durationMillis
) {
}
