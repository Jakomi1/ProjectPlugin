package de.jakomi1.player;

import de.jakomi1.permission.RoleTable;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.playtime.PlaytimeTable;
import de.jakomi1.project.whitelist.WhitelistTable;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;

public final class PlayerLookup {

    public record ResolvedPlayer(UUID uuid, String name, boolean online) {
    }

    private PlayerLookup() {
    }

    public static ResolvedPlayer resolve(ProjectServer server, String name) {
        if (server == null || name == null || name.isBlank()) return null;

        String query = name.trim();

        Player online = Bukkit.getPlayerExact(query);
        if (online != null) {
            return new ResolvedPlayer(online.getUniqueId(), online.getName(), true);
        }

        ResolvedPlayer known = fromWhitelist(server, query);
        if (known == null) known = fromRoles(server, query);
        if (known == null) known = fromPlaytime(server, query);
        if (known == null) known = fromServerCache(query);

        return known;
    }

    private static ResolvedPlayer fromWhitelist(ProjectServer server, String query) {
        for (WhitelistTable.WhitelistEntry entry : server.whitelist().table().all()) {
            if (!matches(entry.name(), query)) continue;

            if (entry.uuid() == null) continue;

            return new ResolvedPlayer(entry.uuid(), entry.name(), false);
        }

        return null;
    }

    private static ResolvedPlayer fromRoles(ProjectServer server, String query) {
        for (Map.Entry<String, RoleTable.RoleEntry> entry
                : server.permissions().table().entrySet()) {

            if (!matches(entry.getValue().name(), query)) continue;

            UUID uuid = parseUuid(entry.getKey());
            if (uuid == null) continue;

            return new ResolvedPlayer(uuid, entry.getValue().name(), false);
        }

        return null;
    }

    private static ResolvedPlayer fromPlaytime(ProjectServer server, String query) {
        for (Map.Entry<UUID, PlaytimeTable.PlaytimeEntry> entry
                : server.playtime().table().entrySet()) {

            if (!matches(entry.getValue().name(), query)) continue;

            return new ResolvedPlayer(entry.getKey(), entry.getValue().name(), false);
        }

        return null;
    }

    private static ResolvedPlayer fromServerCache(String query) {
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(query);
        if (cached == null || cached.getUniqueId() == null) return null;

        String known = cached.getName() != null ? cached.getName() : query;

        return new ResolvedPlayer(cached.getUniqueId(), known, false);
    }

    private static boolean matches(String stored, String query) {
        return stored != null && stored.equalsIgnoreCase(query);
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
