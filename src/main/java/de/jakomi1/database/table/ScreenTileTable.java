package de.jakomi1.database.table;

import de.jakomi1.database.KeyValueTable;

/**
 * Persists the map ids used by a screen tile.
 * <p>
 * Reusing the map ids is important: every {@code Bukkit.createMap} adds a new
 * map to the world data which Minecraft can never delete again. Without this
 * table each server start (or reload) would permanently add one map per tile.
 * The key is {@code <screen-id>:<tile-index>}, the value is the map id.
 */
public final class ScreenTileTable extends KeyValueTable<String, Integer> {

    public ScreenTileTable() {
        super("screen_tiles", String.class, Integer.class, "tile_key", "map_id");
    }
}
