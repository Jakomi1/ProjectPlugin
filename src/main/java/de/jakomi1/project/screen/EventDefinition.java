package de.jakomi1.project.screen;

import java.util.List;

/**
 * Event sequence which can be triggered on a screen.
 */
public record EventDefinition(
        String id,
        int priority,
        List<PlaybackItem> sequence
) {
}
