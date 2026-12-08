package de.jakomi1.project.screen;

import java.util.UUID;

/**
 * Position of a player which is relevant for the proximity based screen rendering.
 * <p>
 * The world is stored as the world name to make comparisons between the
 * configured screen world and the runtime position cheap and safe.
 */
public record ViewerPosition(UUID player, String world, double x, double y, double z) {
}
