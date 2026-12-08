package de.jakomi1.project.screen;

import org.bukkit.NamespacedKey;
import org.bukkit.map.MapPalette;

import java.util.UUID;

/**
 * Default {@link ScreenEngine} which renders screens into a grid of Minecraft
 * maps held by invisible item frames.
 * <p>
 * Every tile of a screen is backed by exactly one {@link org.bukkit.map.MapView}
 * and one {@link org.bukkit.map.MapRenderer}. Frames are rendered letterboxed so
 * that the source aspect ratio is never distorted. Item frames and maps are only
 * created, updated and removed on the region thread which owns the screen.
 */
public final class MapScreenEngine implements ScreenEngine {

    private final de.jakomi1.project.ProjectServer server;
    private final NamespacedKey screenKey;
    private final NamespacedKey indexKey;
    private final byte[] palette = new byte[32 * 32 * 32];
    private final byte black;

    public MapScreenEngine(de.jakomi1.project.ProjectServer server) {
        this.server = server;
        this.screenKey = new NamespacedKey(server.plugin(), "screen_tile");
        this.indexKey = new NamespacedKey(server.plugin(), "screen_tile_index");

        for (int index = 0; index < palette.length; index++) {
            int red = ((index >> 10) & 31) << 3;
            int green = ((index >> 5) & 31) << 3;
            int blue = (index & 31) << 3;
            // Use the centre of each 5 bit bucket so the lookup stays stable.
            palette[index] = MapPalette.matchColor(red | 4, green | 4, blue | 4);
        }
        this.black = MapPalette.matchColor(0, 0, 0);
    }

    byte black() {
        return black;
    }

    byte color(int argb) {
        int red = (argb >> 16) & 0xFF;
        int green = (argb >> 8) & 0xFF;
        int blue = argb & 0xFF;
        return palette[((red >> 3) << 10) | ((green >> 3) << 5) | (blue >> 3)];
    }

    @Override
    public ScreenDisplay create(ScreenDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("definition");
        }
        org.bukkit.World world = server.world(definition.world());
        if (world == null) {
            throw new IllegalStateException("world not loaded: " + definition.world());
        }
        return new MapScreenDisplay(this, server, definition, world, screenKey, indexKey);
    }

    @Override
    public void renderFrame(ScreenDisplay display, int[] pixels, int width, int height) {
        asMapDisplay(display).render(pixels, width, height);
    }

    @Override
    public void spawn(ScreenDisplay display, UUID viewer) {
        asMapDisplay(display).spawn(viewer);
    }

    @Override
    public void despawn(ScreenDisplay display, UUID viewer) {
        asMapDisplay(display).despawn(viewer);
    }

    @Override
    public void resize(ScreenDisplay display, ScreenDefinition definition) {
        asMapDisplay(display).resize(definition);
    }

    @Override
    public void dispose(ScreenDisplay display) {
        asMapDisplay(display).dispose();
    }

    private MapScreenDisplay asMapDisplay(ScreenDisplay display) {
        if (!(display instanceof MapScreenDisplay mapDisplay)) {
            throw new IllegalArgumentException("Unsupported screen display: " + display);
        }
        return mapDisplay;
    }
}
