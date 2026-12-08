package de.jakomi1.project.screen;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Playlist of playback items with anti-repeat and weighting settings.
 */
public record Playlist(
        String id,
        List<PlaybackItem> items,
        int historyWindow,
        int categoryHistoryWindow
) {
}
