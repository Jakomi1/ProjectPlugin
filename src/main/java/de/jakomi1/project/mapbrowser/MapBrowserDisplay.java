package de.jakomi1.project.mapbrowser;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BlockVector;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime model of a single map browser display.
 * <p>
 * A display combines a browser instance (provided by the engine) with the world
 * geometry and the viewers which are currently watching it.
 */
public final class MapBrowserDisplay {

    private final int id;
    private final World world;
    private final BlockFace facing;

    private volatile String url;
    private volatile BlockVector location;
    private volatile int width;
    private volatile int height;
    private volatile int scale;

    private volatile MapBrowserInstance browser;
    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();

    public MapBrowserDisplay(int id, String url, World world, BlockVector location,
                             int width, int height, int scale, BlockFace facing) {
        this.id = id;
        this.url = url;
        this.world = world;
        this.location = location;
        this.width = width;
        this.height = height;
        this.scale = scale;
        this.facing = facing;
    }

    public int id() {
        return id;
    }

    public String url() {
        return url;
    }

    public World world() {
        return world;
    }

    public BlockVector location() {
        return location;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int scale() {
        return scale;
    }

    public BlockFace facing() {
        return facing;
    }

    public MapBrowserInstance browser() {
        return browser;
    }

    public void setBrowser(MapBrowserInstance browser) {
        this.browser = browser;
    }

    public void setLocation(BlockVector location) {
        this.location = location;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public void setHeight(int height) {
        this.height = height;
    }

    public void setScale(int scale) {
        this.scale = scale;
    }

    public boolean hasBrowser() {
        return browser != null && browser.alive();
    }

    public Set<UUID> viewers() {
        return Collections.unmodifiableSet(viewers);
    }

    public boolean hasViewer(UUID uuid) {
        return uuid != null && viewers.contains(uuid);
    }

    public void addViewer(UUID uuid) {
        if (uuid != null) {
            viewers.add(uuid);
        }
    }

    public void removeViewer(UUID uuid) {
        if (uuid != null) {
            viewers.remove(uuid);
        }
    }

    public void cleanup() {
        browser = null;
        viewers.clear();
    }

    // ------------------------------------------------------------------
    // persistence
    // ------------------------------------------------------------------

    private static final char FIELD = '\u001F';

    /**
     * Serializes the persistent geometry and url of this display.
     */
    public String encode() {
        return String.join(String.valueOf(FIELD),
                Integer.toString(id),
                url,
                world == null ? "" : world.getName(),
                Integer.toString(location.getBlockX()),
                Integer.toString(location.getBlockY()),
                Integer.toString(location.getBlockZ()),
                Integer.toString(width),
                Integer.toString(height),
                Integer.toString(scale),
                facing == null ? "" : facing.name());
    }

    /**
     * Reads a display previously written by {@link #encode()}.
     *
     * @return the display, or {@code null} if the value is malformed or its world
     * is not loaded
     */
    public static MapBrowserDisplay decode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }

        String[] parts = raw.split(String.valueOf(FIELD), -1);
        if (parts.length < 10) {
            return null;
        }

        try {
            World world = parts[2].isBlank() ? null : Bukkit.getWorld(parts[2]);
            if (world == null) {
                return null;
            }

            BlockVector location = new BlockVector(
                    Integer.parseInt(parts[3]),
                    Integer.parseInt(parts[4]),
                    Integer.parseInt(parts[5]));

            BlockFace face = parts[9].isBlank()
                    ? BlockFace.NORTH
                    : BlockFace.valueOf(parts[9]);

            return new MapBrowserDisplay(
                    Integer.parseInt(parts[0]),
                    parts[1],
                    world,
                    location,
                    Integer.parseInt(parts[6]),
                    Integer.parseInt(parts[7]),
                    Integer.parseInt(parts[8]),
                    face);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
