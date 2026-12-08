package de.jakomi1.project.screen;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Map;

/**
 * Permission handling of the screen feature.
 */
public final class ScreenPermissions {

    public static final String ADMIN = "project.screen.admin";
    public static final String SEE_ALL = "project.screen.see.*";
    public static final String LIVE = "project.screen.menu.live";

    private static final Map<String, String> COMMAND_NODES = Map.ofEntries(
            Map.entry("create", "project.screen.create"),
            Map.entry("clone", "project.screen.clone"),
            Map.entry("list", "project.screen.list"),
            Map.entry("start", "project.screen.start"),
            Map.entry("stop", "project.screen.stop"),
            Map.entry("remove", "project.screen.remove"),
            Map.entry("status", "project.screen.status"),
            Map.entry("source", "project.screen.source"),
            Map.entry("playlist", "project.screen.playlist"),
            Map.entry("event", "project.screen.event"),
            Map.entry("set", "project.screen.set"),
            Map.entry("reload", "project.screen.reload"),
            Map.entry("debug", "project.screen.debug"),
            Map.entry("menu", "project.screen.menu.dashboard"),
            Map.entry("studio", "project.screen.menu.dashboard"),
            Map.entry("web", "project.screen.web"),
            Map.entry("vote", "project.screen.vote"),
            Map.entry("mediamtx", "project.screen.mediamtx")
    );

    private ScreenPermissions() {
    }

    public static String commandNode(String subcommand) {
        return COMMAND_NODES.get(subcommand);
    }

    public static String viewNode(String screenId) {
        return "project.screen.see." + ScreenDefinition.normalizeId(screenId);
    }

    public static boolean canUse(CommandSender sender, String subcommand) {
        String node = commandNode(subcommand);
        return node == null || sender.hasPermission(ADMIN) || sender.hasPermission(node);
    }

    public static boolean canView(Player player, ScreenDefinition definition) {
        if (!definition.permissionRequired()) {
            return true;
        }
        if (player == null) {
            return false;
        }
        return player.hasPermission(ADMIN)
                || player.hasPermission(SEE_ALL)
                || player.hasPermission(viewNode(definition.id()));
    }
}
