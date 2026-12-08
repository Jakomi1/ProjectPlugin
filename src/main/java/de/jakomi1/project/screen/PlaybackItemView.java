package de.jakomi1.project.screen;

/**
 * View of a single playback item used for listing and simulation.
 */
public record PlaybackItemView(
        String id,
        String type,
        String value,
        int weight,
        double probability,
        long durationMillis,
        long cooldownMillis,
        boolean enabled,
        String conditions
) {
}
