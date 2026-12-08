package de.jakomi1.database.table;

import de.jakomi1.database.KeyValueTable;

/**
 * Persists the geometry and url of every map browser display so that displays
 * survive restarts and plugin reloads.
 */
public final class BrowserTable extends KeyValueTable<Integer, String> {

    public BrowserTable() {
        super("browser_displays", Integer.class, String.class, "display_id", "definition");
    }
}
