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
        String playlist,
        double volume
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
        volume = Double.isFinite(volume) ? Math.max(0.0, Math.min(2.0, volume)) : 1.0;
    }

    static String normalizeId(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    static boolean isValidId(String value) {
        return VALID_ID.matcher(normalizeId(value)).matches();
    }

    public ScreenDefinition withSource(ScreenSource value) {
        return new ScreenDefinition(id, value, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist, volume);
    }

    public ScreenDefinition withFps(double value) {
        return new ScreenDefinition(id, source, value, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist, volume);
    }

    public ScreenDefinition withDistance(double value) {
        return new ScreenDefinition(id, source, fps, value, world, location,
                width, height, facing, enabled, permissionRequired, playlist, volume);
    }

    public ScreenDefinition withEnabled(boolean value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, value, permissionRequired, playlist, volume);
    }

    public ScreenDefinition withPermissionRequired(boolean value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, value, playlist, volume);
    }

    public ScreenDefinition withPlaylist(String value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, value, volume);
    }

    /**
     * Returns a copy with a new playback volume. {@code 1.0} is the source volume,
     * smaller values are quieter and {@code 0.0} mutes the screen.
     */
    public ScreenDefinition withVolume(double value) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist, value);
    }

    /**
     * Returns a copy with a new physical placement. The renderer resizes itself
     * on the next flush when the geometry changed.
     */
    public ScreenDefinition withGeometry(String world, BlockVector location, int width, int height, BlockFace facing) {
        return new ScreenDefinition(id, source, fps, distance, world, location,
                width, height, facing, enabled, permissionRequired, playlist, volume);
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
                other.playlist,
                other.volume
        );
    }

    public BlockVector secondCorner() {
        return ScreenPolicy.secondCorner(location, facing, width, height);
    }

    // ------------------------------------------------------------------
    // persistence
    // ------------------------------------------------------------------

    private static final char FIELD = '\u001F';

    /**
     * Serializes this definition into a single database value.
     */
    public String encode() {
        return String.join(String.valueOf(FIELD),
                id,
                source.type().id(),
                source.value(),
                Double.toString(fps),
                Double.toString(distance),
                world,
                location == null ? "" : Integer.toString(location.getBlockX()),
                location == null ? "" : Integer.toString(location.getBlockY()),
                location == null ? "" : Integer.toString(location.getBlockZ()),
                Integer.toString(width),
                Integer.toString(height),
                facing == null ? "" : facing.name(),
                Boolean.toString(enabled),
                Boolean.toString(permissionRequired),
                playlist,
                Double.toString(volume));
    }

    /**
     * Reads a definition previously written by {@link #encode()}.
     *
     * @return the definition, or {@code null} if the value is malformed
     */
    public static ScreenDefinition decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        String[] parts = raw.split(String.valueOf(FIELD), -1);
        if (parts.length < 15) {
            return null;
        }

        try {
            SourceType type = SourceType.parse(parts[1]);
            if (type == null) {
                type = SourceType.RTMP;
            }

            BlockVector location = parts[6].isBlank()
                    ? null
                    : new BlockVector(
                    Integer.parseInt(parts[6]),
                    Integer.parseInt(parts[7]),
                    Integer.parseInt(parts[8]));

            BlockFace face = parts[11].isBlank()
                    ? BlockFace.NORTH
                    : BlockFace.valueOf(parts[11]);

            // Older rows do not contain the volume field, so default to 1.0.
            double volume = parts.length >= 16 ? Double.parseDouble(parts[15]) : 1.0D;

            return new ScreenDefinition(
                    parts[0],
                    new ScreenSource(type, parts[2]),
                    Double.parseDouble(parts[3]),
                    Double.parseDouble(parts[4]),
                    parts[5],
                    location,
                    Integer.parseInt(parts[9]),
                    Integer.parseInt(parts[10]),
                    face,
                    Boolean.parseBoolean(parts[12]),
                    Boolean.parseBoolean(parts[13]),
                    parts[14],
                    volume);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
