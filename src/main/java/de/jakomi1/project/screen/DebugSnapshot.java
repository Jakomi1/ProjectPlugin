package de.jakomi1.project.screen;

/**
 * Snapshot of the internal debug and runtime state of the screen feature.
 * <p>
 * The snapshot is used by the debug command and by the studio integrations to
 * inspect the state of the media sources and the render loops of the screens.
 */
public record DebugSnapshot(
        String streamState,
        String streamError,
        int sourceWidth,
        int sourceHeight,
        long reconnects,
        long lastFrameAgeMillis,
        long receivedFrames,
        long renderedFrames,
        long replacedFrames,
        boolean frameQueued,
        long lastRenderNanos,
        long averageRenderNanos,
        long buffers,
        double effectiveFps,
        String renderError,
        int screens,
        int enabledScreens,
        int sources
) {
}
