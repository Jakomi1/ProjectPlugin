package de.jakomi1.project.screen;

import de.jakomi1.database.table.ScreenTileTable;
import org.bukkit.NamespacedKey;
import org.bukkit.map.MapPalette;

import java.awt.Color;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
    private final ScreenTileTable tileTable;
    private final NamespacedKey screenKey;
    private final NamespacedKey indexKey;
    private final byte[] palette = new byte[32 * 32 * 32];
    private final byte black;
    private final Map<String, MapScreenDisplay> displays = new ConcurrentHashMap<>();

    public MapScreenEngine(de.jakomi1.project.ProjectServer server) {
        this(server, null);
    }

    @SuppressWarnings({"deprecation", "removal"}) // MapPalette.matchColor is the only available lookup in this server API.
    public MapScreenEngine(de.jakomi1.project.ProjectServer server, ScreenTileTable tileTable) {
        this.server = server;
        this.tileTable = tileTable;
        this.screenKey = new NamespacedKey(server.plugin(), "screen_tile");
        this.indexKey = new NamespacedKey(server.plugin(), "screen_tile_index");

        for (int index = 0; index < palette.length; index++) {
            int red = ((index >> 10) & 31) << 3;
            int green = ((index >> 5) & 31) << 3;
            int blue = (index & 31) << 3;
            // Use the centre of each 5 bit bucket so the lookup stays stable.
            palette[index] = MapPalette.matchColor(new Color(red | 4, green | 4, blue | 4));
        }
        this.black = MapPalette.matchColor(Color.BLACK);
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
        MapScreenDisplay display = new MapScreenDisplay(this, server, definition, world,
                screenKey, indexKey, tileTable);
        displays.put(definition.id(), display);
        return display;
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
        MapScreenDisplay mapDisplay = asMapDisplay(display);
        displays.remove(mapDisplay.id(), mapDisplay);
        mapDisplay.dispose();
    }

    /**
     * Removes item frames / displays of this engine which are not tracked by an
     * active display. Runs on the region thread owning the chunk.
     */
    @Override
    public void cleanupChunk(org.bukkit.Chunk chunk) {
        if (chunk == null) {
            return;
        }
        for (org.bukkit.entity.Entity entity : chunk.getEntities()) {
            if (!isScreenEntity(entity)) {
                continue;
            }
            String screenId = entity.getPersistentDataContainer()
                    .get(screenKey, org.bukkit.persistence.PersistentDataType.STRING);
            if (screenId == null) {
                continue;
            }
            MapScreenDisplay display = displays.get(screenId);
            if (display != null && display.tracks(entity.getUniqueId())) {
                continue;
            }
            entity.remove();
        }
    }

    private static boolean isScreenEntity(org.bukkit.entity.Entity entity) {
        return entity instanceof org.bukkit.entity.ItemFrame
                || entity instanceof org.bukkit.entity.ItemDisplay;
    }

    private MapScreenDisplay asMapDisplay(ScreenDisplay display) {
        if (!(display instanceof MapScreenDisplay mapDisplay)) {
            throw new IllegalArgumentException("Unsupported screen display: " + display);
        }
        return mapDisplay;
    }
}
