package de.jakomi1.project.screen;

import java.util.Map;

/**
 * Status of a running vote for a screen.
 */
public record VoteStatus(
        String screen,
        long remainingMillis,
        Map<String, Integer> results,
        int votes
) {
}
