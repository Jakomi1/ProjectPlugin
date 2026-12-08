package de.jakomi1.database.table;

import de.jakomi1.database.KeyValueTable;

/**
 * Persists the immutable {@code ScreenDefinition} of every managed screen so that
 * screens survive restarts and plugin reloads.
 */
public final class ScreenTable extends KeyValueTable<String, String> {

    public ScreenTable() {
        super("screen_definitions", String.class, String.class, "screen_id", "definition");
    }
}
