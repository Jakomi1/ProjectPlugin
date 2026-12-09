package de.jakomi1.project.screen;

import de.jakomi1.database.table.ScreenTileTable;
import de.jakomi1.project.ProjectServer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Rotation;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BlockVector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One screen rendered as a grid of invisible item frames holding maps.
 * <p>
 * All world and entity access happens on the region thread of the screen. The
 * only cross-thread state is the set of viewers, which is written by the screen
 * manager and read here.
 */
final class MapScreenDisplay implements ScreenDisplay {

    private static final int TILE_PIXELS = 128;
    private static final int TILE_AREA = TILE_PIXELS * TILE_PIXELS;

    static int tilePixels() {
        return TILE_PIXELS;
    }

    private static byte[] filledTile() {
        byte[] arr = new byte[TILE_AREA];
        java.util.Arrays.fill(arr, (byte) 34);
        return arr;
    }

    private final MapScreenEngine engine;
    private final ProjectServer server;
    private final World world;
    private final NamespacedKey screenKey;
    private final NamespacedKey indexKey;
    private final ScreenTileTable tileTable;

    private final Set<UUID> viewers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, int[]> sentVersions = new ConcurrentHashMap<>();
    private final Set<UUID> trackedFrames = ConcurrentHashMap.newKeySet();

    private ScreenDefinition definition;
    private volatile int columns;
    private volatile int rows;
    private Tile[] tiles;
    private boolean alive = true;
    private boolean framesCleaned;
    private boolean framesSpawned;
    private long nextEnsureMillis;
    private int lastEnsureSpawned = -1;
    private int lastEnsureFailed = -1;

    MapScreenDisplay(MapScreenEngine engine, ProjectServer server, ScreenDefinition definition,
                     World world, NamespacedKey screenKey, NamespacedKey indexKey,
                     ScreenTileTable tileTable) {
        this.engine = engine;
        this.server = server;
        this.definition = definition;
        this.world = world;
        this.screenKey = screenKey;
        this.indexKey = indexKey;
        this.tileTable = tileTable;
        this.columns = Math.max(1, definition.width());
        this.rows = Math.max(1, definition.height());
        buildTiles();
    }

    String id() {
        return definition.id();
    }

    /**
     * @return {@code true} if the entity is a frame which is currently managed by
     * this display and must not be removed by the stale entity cleanup
     */
    boolean tracks(UUID entityId) {
        return entityId != null && trackedFrames.contains(entityId);
    }

    @Override
    public int pixelWidth() {
        return columns * TILE_PIXELS;
    }

    @Override
    public int pixelHeight() {
        return rows * TILE_PIXELS;
    }

    @Override
    public boolean alive() {
        return alive && world != null;
    }

    void spawn(UUID viewer) {
        if (!alive || viewer == null) {
            return;
        }
        if (!viewers.add(viewer)) {
            return;
        }
        ensureFrames();
        Player player = Bukkit.getPlayer(viewer);
        if (player == null || !player.isOnline()) {
            ScreenDebug.info("[Screen] spawn: player offline " + viewer);
            return;
        }
        ScreenDebug.info("[Screen] spawn viewer=" + player.getName() + " screen=" + definition.id() + " framesSpawned=" + framesSpawned);
        sendAll(player, viewer);
    }

    void despawn(UUID viewer) {
        if (viewer == null) {
            return;
        }
        viewers.remove(viewer);
        sentVersions.remove(viewer);
        if (viewers.isEmpty()) {
            removeFrames();
        }
    }

    void resize(ScreenDefinition updated) {
        if (updated == null) {
            return;
        }

        int safeColumns = Math.max(1, updated.width());
        int safeRows = Math.max(1, updated.height());
        boolean geometryChanged = safeColumns != columns
                || safeRows != rows
                || definition.location() == null
                || !definition.location().equals(updated.location())
                || definition.facing() != updated.facing();

        if (!geometryChanged) {
            definition = updated;
            return;
        }

        // Remove with the *old* geometry first, otherwise the tagged scan would
        // look at the new bounds and leave the previous frames behind.
        removeFrames();
        releaseTiles();
        definition = updated;
        columns = safeColumns;
        rows = safeRows;
        framesCleaned = false;
        framesSpawned = false;
        sentVersions.clear();
        buildTiles();
    }

    void dispose() {
        if (!alive) {
            return;
        }
        alive = false;
        viewers.clear();
        sentVersions.clear();
        trackedFrames.clear();
        removeFrames();
        releaseTiles();
        tiles = null;
    }

    // ------------------------------------------------------------------
    // rendering
    // ------------------------------------------------------------------

    void render(int[] pixels, int sourceWidth, int sourceHeight) {
        if (!alive || pixels == null || sourceWidth <= 0 || sourceHeight <= 0) {
            return;
        }

        Tile[] currentTiles = tiles;
        if (currentTiles == null || currentTiles.length == 0) {
            return;
        }

        ensureFrames();

        int targetWidth = pixelWidth();
        int targetHeight = pixelHeight();

        double scale = Math.min(
                targetWidth / (double) sourceWidth,
                targetHeight / (double) sourceHeight);
        if (!Double.isFinite(scale) || scale <= 0) {
            return;
        }

        int drawWidth = Math.max(1, (int) Math.round(sourceWidth * scale));
        int drawHeight = Math.max(1, (int) Math.round(sourceHeight * scale));
        int offsetX = Math.max(0, (targetWidth - drawWidth) / 2);
        int offsetY = Math.max(0, (targetHeight - drawHeight) / 2);

        boolean[] dirty = new boolean[currentTiles.length];
        boolean anyDirty = false;

        for (Tile tile : currentTiles) {
            byte[] write = tile.scratch;
            int tileOriginX = tile.column * TILE_PIXELS;
            int tileOriginY = tile.row * TILE_PIXELS;

            for (int y = 0; y < TILE_PIXELS; y++) {
                int screenY = tileOriginY + y;
                int sourceY = -1;
                if (screenY >= offsetY && screenY < offsetY + drawHeight) {
                    sourceY = (int) ((screenY - offsetY) * (long) sourceHeight / drawHeight);
                }

                int rowOffset = y * TILE_PIXELS;
                if (sourceY < 0) {
                    java.util.Arrays.fill(write, rowOffset, rowOffset + TILE_PIXELS, engine.black());
                    continue;
                }

                int sourceRow = sourceY * sourceWidth;
                for (int x = 0; x < TILE_PIXELS; x++) {
                    int screenX = tileOriginX + x;
                    byte color;
                    if (screenX >= offsetX && screenX < offsetX + drawWidth) {
                        int sourceX = (int) ((screenX - offsetX) * (long) sourceWidth / drawWidth);
                        color = engine.color(pixels[sourceRow + sourceX]);
                    } else {
                        color = engine.black();
                    }
                    write[rowOffset + x] = color;
                }
            }

            if (!java.util.Arrays.equals(write, tile.colors)) {
                byte[] previous = tile.colors;
                tile.colors = write;
                tile.scratch = previous;
                tile.version++;
                dirty[tile.index] = true;
                anyDirty = true;
            }
        }

        if (!anyDirty) {
            return;
        }

        for (UUID viewer : viewers) {
            Player player = Bukkit.getPlayer(viewer);
            if (player == null || !player.isOnline()) {
                continue;
            }

            int[] sent = sentVersions.get(viewer);
            if (sent == null || sent.length != currentTiles.length) {
                sendAll(player, viewer);
                continue;
            }

            for (Tile tile : currentTiles) {
                if (!dirty[tile.index] || sent[tile.index] == tile.version) {
                    continue;
                }
                player.sendMap(tile.view);
                sent[tile.index] = tile.version;
            }
        }
    }

    private void sendAll(Player player, UUID viewer) {
        Tile[] currentTiles = tiles;
        if (player == null || currentTiles == null) {
            return;
        }

        int[] sent;
        int[] previous = sentVersions.get(viewer);
        if (previous != null && previous.length == currentTiles.length) {
            sent = previous;
        } else {
            sent = new int[currentTiles.length];
            java.util.Arrays.fill(sent, -1);
            sentVersions.put(viewer, sent);
        }

        for (Tile tile : currentTiles) {
            player.sendMap(tile.view);
            sent[tile.index] = tile.version;
        }
    }

    // ------------------------------------------------------------------
    // map and frame lifecycle
    // ------------------------------------------------------------------

    private void buildTiles() {
        Tile[] next = new Tile[columns * rows];
        int index = 0;
        boolean persisted = false;
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                String tileKey = tileKey(index);
                MapView view = reuseMap(tileKey);
                if (view != null) {
                    // A reused view may still carry renderers from an earlier
                    // display instance; remove them before attaching the new one.
                    for (MapRenderer renderer : view.getRenderers()) {
                        view.removeRenderer(renderer);
                    }
                } else {
                    view = Bukkit.createMap(world);
                    persisted = true;
                }

                if (tileTable != null) {
                    Integer stored = tileTable.get(tileKey);
                    if (stored == null || stored != view.getId()) {
                        tileTable.put(tileKey, view.getId());
                        persisted = true;
                    }
                }

                Tile tile = new Tile(index, column, row, view);
                view.addRenderer(tile.renderer);
                next[index] = tile;
                index++;
            }
        }
        tiles = next;
        framesSpawned = false;
        if (persisted && tileTable != null) {
            tileTable.flushAsync();
        }
    }

    private String tileKey(int index) {
        return definition.id() + ":" + index;
    }

    /**
     * Reuses a previously persisted map id so restarts and reloads do not
     * permanently create new maps in the world data.
     */
    private MapView reuseMap(String tileKey) {
        if (tileTable == null) {
            return null;
        }
        Integer mapId = tileTable.get(tileKey);
        if (mapId == null) {
            return null;
        }
        try {
            return Bukkit.getMap(mapId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void releaseTiles() {
        Tile[] currentTiles = tiles;
        if (currentTiles == null) {
            return;
        }
        for (Tile tile : currentTiles) {
            if (tile.view != null) {
                try {
                    tile.view.removeRenderer(tile.renderer);
                } catch (Throwable ignored) {
                    // the map may already be gone
                }
            }
        }
    }

    private void ensureFrames() {
        Tile[] currentTiles = tiles;
        if (currentTiles == null || !alive || viewers.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextEnsureMillis) {
            return;
        }
        nextEnsureMillis = now + (framesSpawned ? 1000L : 250L);

        if (!framesCleaned) {
            framesCleaned = true;
            removeTaggedFrames();
        }

        boolean complete = true;
        int spawned = 0;
        int failed = 0;
        for (Tile tile : currentTiles) {
            if (tile.frameId != null) {
                Entity existing = world.getEntity(tile.frameId);
                if (existing instanceof ItemFrame && existing.isValid()) {
                    trackedFrames.add(tile.frameId);
                    spawned++;
                    continue;
                }
                // An unloaded chunk does not return its entities. Keep the id in
                // that case, otherwise the old frame would survive in the chunk
                // and we would spawn a duplicate once it loads again.
                BlockVector location = tileLocation(tile.column, tile.row);
                if (location != null
                        && !world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
                    failed++;
                    complete = false;
                    continue;
                }
                trackedFrames.remove(tile.frameId);
                tile.frameId = null;
            }
            if (spawnFrame(tile)) {
                spawned++;
            } else {
                failed++;
                complete = false;
            }
        }
        framesSpawned = complete;
        if (spawned != lastEnsureSpawned || failed != lastEnsureFailed) {
            lastEnsureSpawned = spawned;
            lastEnsureFailed = failed;
            ScreenDebug.info("[Screen] ensureFrames screen=" + definition.id() + " spawned=" + spawned + " failed=" + failed + " complete=" + complete);
        }
    }

    private boolean spawnFrame(Tile tile) {
        BlockVector location = tileLocation(tile.column, tile.row);
        if (location == null) {
            return false;
        }

        int blockX = location.getBlockX();
        int blockY = location.getBlockY();
        int blockZ = location.getBlockZ();
        if (!world.isChunkLoaded(blockX >> 4, blockZ >> 4)) {
            return false;
        }

        BlockFace facing = definition.facing();
        if (facing == null) {
            facing = BlockFace.NORTH;
        }
        Location spawnLocation = new Location(world, blockX + 0.5D, blockY + 0.5D, blockZ + 0.5D);
        BlockFace frameFacing = facing;

        try {
            ItemFrame frame = world.spawn(spawnLocation, ItemFrame.class, created -> {
                created.setFacingDirection(frameFacing, true);
                created.setRotation(Rotation.NONE);
                created.setFixed(true);
                // Invisible frame border: only the map itself is rendered, so tiles connect seamlessly.
                created.setVisible(false);
                created.setInvulnerable(true);
                created.setPersistent(true);
                created.setItemDropChance(0.0F);
                created.setItem(mapItem(tile), false);
                created.getPersistentDataContainer().set(screenKey, PersistentDataType.STRING, definition.id());
                created.getPersistentDataContainer().set(indexKey, PersistentDataType.INTEGER, tile.index);
            });
            tile.frameId = frame.getUniqueId();
            trackedFrames.add(tile.frameId);
            return true;
        } catch (Throwable throwable) {
            Bukkit.getLogger().warning("[Screen] spawnFrame failed screen=" + definition.id() + " tile=" + tile.index + " at " + blockX + "," + blockY + "," + blockZ + ": " + throwable);
            return false;
        }
    }

    private ItemStack mapItem(Tile tile) {
        ItemStack item = new ItemStack(Material.FILLED_MAP);
        if (item.getItemMeta() instanceof MapMeta meta) {
            meta.setMapView(tile.view);
            item.setItemMeta(meta);
        }
        return item;
    }

    private BlockVector tileLocation(int column, int row) {
        BlockVector first = definition.location();
        BlockFace facing = definition.facing();
        if (first == null || facing == null) {
            return null;
        }

        int x = first.getBlockX();
        int y = first.getBlockY() - row;
        int z = first.getBlockZ();

        switch (facing) {
            case EAST -> z = first.getBlockZ() - column;
            case WEST -> z = first.getBlockZ() + column;
            case NORTH -> x = first.getBlockX() - column;
            case SOUTH -> x = first.getBlockX() + column;
            default -> {
                return null;
            }
        }
        return new BlockVector(x, y, z);
    }

    private void removeFrames() {
        Tile[] currentTiles = tiles;
        if (currentTiles != null) {
            for (Tile tile : currentTiles) {
                UUID frameId = tile.frameId;
                if (frameId == null) {
                    continue;
                }
                trackedFrames.remove(frameId);
                try {
                    Entity entity = world.getEntity(frameId);
                    if (entity != null) {
                        removeEntitySafely(entity);
                    }
                } catch (Throwable ignored) {
                    // Folia may refuse entity access from a foreign thread; the
                    // tagged bound scan below removes the frame region-safely.
                }
                tile.frameId = null;
            }
        }
        removeTaggedFrames();
        framesSpawned = false;
        framesCleaned = false;
    }

    private void removeTaggedFrames() {
        if (world == null || definition.location() == null) {
            return;
        }

        try {
            Bounds bounds = bounds();
            if (bounds == null) {
                return;
            }
            String screenId = definition.id();
            Location center = new Location(world, bounds.centerX(), bounds.centerY(), bounds.centerZ());
            server.scheduler().runRegion(center, () -> {
                try {
                    List<Entity> entities = new ArrayList<>(world.getNearbyEntities(
                            center, bounds.radiusX(), bounds.radiusY(), bounds.radiusZ()));
                    for (Entity entity : entities) {
                        boolean taggedScreenEntity = (entity instanceof ItemFrame || entity instanceof org.bukkit.entity.ItemDisplay)
                                && screenId.equals(entity.getPersistentDataContainer()
                                .get(screenKey, PersistentDataType.STRING));
                        if (taggedScreenEntity && !trackedFrames.contains(entity.getUniqueId())) {
                            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                                entity.remove();
                            } else {
                                server.scheduler().runEntity(entity, entity::remove);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    // Cleanup is best effort.
                }
            });
        } catch (Throwable ignored) {
            // Cleanup is best effort; frames are tagged so a later pass can retry.
        }
    }

    private void removeEntitySafely(Entity entity) {
        try {
            if (Bukkit.isOwnedByCurrentRegion(entity)) {
                entity.remove();
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to scheduler.
        }
        try {
            server.scheduler().runEntity(entity, () -> {
                try {
                    if (entity.isValid()) {
                        entity.remove();
                    }
                } catch (Throwable ignored) {
                    // best effort
                }
            });
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private Bounds bounds() {
        BlockVector first = definition.location();
        BlockVector second = definition.secondCorner();
        if (first == null || second == null) {
            return null;
        }

        int minX = Math.min(first.getBlockX(), second.getBlockX());
        int maxX = Math.max(first.getBlockX(), second.getBlockX());
        int minY = Math.min(first.getBlockY(), second.getBlockY());
        int maxY = Math.max(first.getBlockY(), second.getBlockY());
        int minZ = Math.min(first.getBlockZ(), second.getBlockZ());
        int maxZ = Math.max(first.getBlockZ(), second.getBlockZ());

        return new Bounds(
                (minX + maxX) / 2.0D + 0.5D,
                (minY + maxY) / 2.0D + 0.5D,
                (minZ + maxZ) / 2.0D + 0.5D,
                (maxX - minX) / 2.0D + 1.5D,
                (maxY - minY) / 2.0D + 1.5D,
                (maxZ - minZ) / 2.0D + 1.5D);
    }

    private record Bounds(double centerX, double centerY, double centerZ,
                          double radiusX, double radiusY, double radiusZ) {
    }

    private final class Tile {

        private final int index;
        private final int column;
        private final int row;
        private final MapView view;
        private final MapRenderer renderer;
        private byte[] colors = filledTile();
        private byte[] scratch = new byte[TILE_AREA];
        private int version;
        private UUID frameId;

        private Tile(int index, int column, int row, MapView view) {
            this.index = index;
            this.column = column;
            this.row = row;
            this.view = view;
            this.renderer = new TileRenderer(this);
        }
    }

    private final class TileRenderer extends MapRenderer {

        private final Tile tile;

        private TileRenderer(Tile tile) {
            super(false);
            this.tile = tile;
        }

        @Override
        public void render(MapView view, MapCanvas canvas, Player player) {
            byte[] colors = tile.colors;
            for (int y = 0; y < TILE_PIXELS; y++) {
                int offset = y * TILE_PIXELS;
                for (int x = 0; x < TILE_PIXELS; x++) {
                    canvas.setPixel(x, y, colors[offset + x]);
                }
            }
        }
    }
}
