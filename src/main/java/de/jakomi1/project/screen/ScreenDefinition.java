package de.jakomi1.project.screen;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BlockVector;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Definition of a screen (map) which can be displayed to players.
 * <p>
 * The definition is immutable and can be copied with the various {@code with...} methods.
 */
public record ScreenDefinition(
        String id,
        ScreenSource source,
        double fps,
        double distance,
        String world,
        BlockVector location,
        int width,
        int height,
        BlockFace facing,
        boolean enabled,
        boolean permissionRequired,
        String playlist
) {

    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_-]{1,32}");

    public ScreenDefinition {
        id = normalizeId(id);
        source = source == null ? ScreenSource.rtmp("") : source;
        world = world == null ? "" : world.trim();
        location = location == null ? null : location.clone();
        playlist = normalizeId(playlist);
        fps = Math.max(0.1, Math.min(20, fps));
        distance = Math.max(8, distance);
    }

    static String normalizeId(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    static boolean isValidId(String value) {
        return VALID_ID.matcher(normalizeId(value)).matches();
    }

    public ScreenDefinition withSource(ScreenSource value) {
        return new ScreenDefinition(id, value, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist);
    }

    public ScreenDefinition withFps(double value) {
        return new ScreenDefinition(id, source, value, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist);
    }

    public ScreenDefinition withDistance(double value) {
        return new ScreenDefinition(id, source, fps, value, world, location,
                width, height, facing, enabled, permissionRequired, playlist);
    }

    public ScreenDefinition withEnabled(boolean value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, value, permissionRequired, playlist);
    }

    public ScreenDefinition withPermissionRequired(boolean value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, value, playlist);
    }

    public ScreenDefinition withPlaylist(String value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, value);
    }

    public boolean hasSameDisplayGeometry(ScreenDefinition other) {
        return other != null
                && java.util.Objects.equals(world, other.world)
                && java.util.Objects.equals(location, other.location)
                && width == other.width
                && height == other.height
                && facing == other.facing;
    }

    public ScreenDefinition withRuntimeSettingsFrom(ScreenDefinition other) {
        return new ScreenDefinition(
                id,
                other.source,
                other.fps,
                other.distance,
                world,
                location,
                width,
                height,
                facing,
                other.enabled,
                other.permissionRequired,
                other.playlist
        );
    }

    public BlockVector secondCorner() {
        return ScreenPolicy.secondCorner(location, facing, width, height);
    }
}
