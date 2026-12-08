package de.jakomi1.project.screen;

/**
 * A single video frame of a screen.
 */
public record ScreenFrame(
        int[] pixels,
        int width,
        int height
) {
}
