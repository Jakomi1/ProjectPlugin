package de.jakomi1.permission;

import de.jakomi1.database.Column;
import de.jakomi1.database.DataType;
import de.jakomi1.database.Table;
import de.jakomi1.database.TableSchema;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

public class PendingRoleTable extends Table<String, String> {

    public static final String COLUMN_NAME = "player_name";
    public static final String COLUMN_ROLE = "role_name";

    public PendingRoleTable() {
        super(TableSchema.of(
                "pending_roles",
                Column.of(COLUMN_NAME, DataType.TEXT),
                Column.of(COLUMN_ROLE, DataType.TEXT)
        ));
    }

    public Role pendingRole(String name) {
        if (name == null || name.isBlank()) return null;

        String stored = get(key(name));
        if (stored == null) return null;

        return Role.role(stored);
    }

    public void set(String name, Role role) {
        if (name == null || name.isBlank() || role == null) return;

        put(key(name), role.name());
        flushAsync();
    }

    public boolean clear(String name) {
        if (name == null || name.isBlank()) return false;

        if (!containsKey(key(name))) return false;

        remove(key(name));
        flushAsync();
        return true;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    @Override
    protected String readKey(ResultSet rs) throws SQLException {
        return rs.getString(COLUMN_NAME);
    }

    @Override
    protected int bindKey(PreparedStatement ps, int index, String key) throws SQLException {
        ps.setString(index, key);
        return index + 1;
    }

    @Override
    protected String readValue(ResultSet rs) throws SQLException {
        return rs.getString(COLUMN_ROLE);
    }

    @Override
    protected int bindValue(PreparedStatement ps, int index, String value) throws SQLException {
        ps.setString(index, value);
        return index + 1;
    }
}
