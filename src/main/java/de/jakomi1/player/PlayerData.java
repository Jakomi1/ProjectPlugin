package de.jakomi1.player;

import de.jakomi1.database.Table;
import de.jakomi1.database.table.SkinTable;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.combat.DamageAttribution;
import de.jakomi1.project.pearl.PearlFixTable;
import de.jakomi1.project.playtime.PlaytimeTable;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;

public final class PlayerData {

    private PlayerData() {
    }

    public static int wipe(ProjectServer server) {
        if (server == null) return 0;

        int removed = 0;

        removed += server.terms().clearAll();
        removed += clear(server.plugin().getDatabase().getTable(PlaytimeTable.class));
        removed += clear(server.plugin().getDatabase().getTable(SkinTable.class));
        removed += clear(server.plugin().getDatabase().getTable(PearlFixTable.class));
        removed += clear(server.commandLog().table());

        wipeOnlinePlayers(server);

        server.plugin().getDatabase().flushAll();

        return removed;
    }

    private static void wipeOnlinePlayers(ProjectServer server) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            server.respawn().forget(player);
            server.combat().deactivatePvp(player);
            DamageAttribution.forget(player);
        }
    }

    private static <K, V> int clear(Table<K, V> table) {
        if (table == null) return 0;

        int removed = table.size();
        if (removed == 0) return 0;

        for (K key : new ArrayList<>(table.keys())) {
            table.remove(key);
        }

        return removed;
    }
}
