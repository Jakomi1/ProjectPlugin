package de.jakomi1.project.mapbrowser;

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
    private final String url;
    private final World world;
    private final BlockVector location;
    private final int width;
    private final int height;
    private final int scale;
    private final BlockFace facing;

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
}
