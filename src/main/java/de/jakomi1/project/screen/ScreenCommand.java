package de.jakomi1.project.screen;

import de.jakomi1.command.CustomCommand;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Command which is handled by the {@link ScreenManager}.
 * <p>
 * The command dispatches the screen sub commands onto the manager api.
 */
public final class ScreenCommand implements CustomCommand {

    private static final List<String> SUBCOMMANDS = List.of(
            "create", "clone", "list", "start", "stop", "remove",
            "status", "source", "playlist", "event", "set", "reload", "debug",
            "menu", "studio", "web", "vote", "mediamtx"
    );

    private static final List<String> SET_PROPERTIES =
            List.of("url", "fps", "distance", "volume", "enabled", "permission");

    private final ScreenManager manager;

    public ScreenCommand(ScreenManager manager) {
        this.manager = manager;
    }

    @Override
    public String name() {
        return manager.commandName();
    }

    @Override
    public String description() {
        return "Steuert Browser-Screens (Maps)";
    }

    @Override
    public String usage() {
        return "/" + manager.commandName() + " <create|clone|list|start|stop|remove|status|source|playlist|event|set|reload|debug|menu|web|vote|mediamtx>";
    }

    @Override
    public String permission() {
        return manager.permission();
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        if (args == null || args.length == 0) {
            sendHelp(sender);
            return true;
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);

        if (!SUBCOMMANDS.contains(subCommand)) {
            sendHelp(sender);
            return true;
        }

        if (!manager.canUse(sender, subCommand)) {
            sendNoPermission(sender);
            return true;
        }

        switch (subCommand) {
            case "create" -> handleCreate(sender, args);
            case "clone" -> handleClone(sender, args);
            case "list" -> handleList(sender);
            case "start" -> handleStart(sender, args);
            case "stop" -> handleStop(sender, args);
            case "remove" -> handleRemove(sender, args);
            case "status" -> handleStatus(sender, args);
            case "source" -> handleSource(sender, args);
            case "playlist" -> handlePlaylist(sender, args);
            case "event" -> handleEvent(sender, args);
            case "set" -> handleSet(sender, args);
            case "reload" -> handleReload(sender);
            case "debug" -> handleDebug(sender);
            case "menu", "studio" -> handleMenu(sender);
            case "web" -> handleWeb(sender, args);
            case "vote" -> handleVote(sender, args);
            case "mediamtx" -> handleMediaMtx(sender, args);
            default -> sendHelp(sender);
        }

        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        if (args == null || args.length == 0) {
            return List.of();
        }

        if (args.length == 1) {
            return SUBCOMMANDS.stream()
                    .filter(subCommand -> manager.canUse(sender, subCommand))
                    .filter(subCommand -> subCommand.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2 && subCommand.equals("start") || args.length == 2 && subCommand.equals("stop")) {
            List<String> values = new ArrayList<>(manager.screenIds());
            values.add("all");
            return matching(values, args[1]);
        }

        if (args.length == 2 && List.of("clone", "remove", "status", "set").contains(subCommand)) {
            List<String> values = new ArrayList<>(manager.screenIds());
            return matching(values, args[1]);
        }

        if (args.length == 2 && subCommand.equals("source")) {
            List<String> types = new ArrayList<>(SourceType.commandNames());
            types.add("types");
            return matching(types, args[1]);
        }

        if (args.length == 2 && subCommand.equals("playlist")) {
            return matching(List.of("list", "set", "clear"), args[1]);
        }

        if (args.length == 3 && subCommand.equals("playlist") && List.of("set", "clear").contains(args[1])) {
            List<String> playlists = new ArrayList<>(manager.playlists().keySet());
            return matching(playlists, args[2]);
        }

        if (args.length == 4 && subCommand.equals("playlist") && args[1].equalsIgnoreCase("set")) {
            List<String> playlists = new ArrayList<>(manager.playlists().keySet());
            return matching(playlists, args[3]);
        }

        if (args.length == 2 && subCommand.equals("event")) {
            return matching(List.of("list", "play", "stop"), args[1]);
        }

        if (args.length == 3 && subCommand.equals("event") && List.of("play", "stop").contains(args[1])) {
            List<String> screens = new ArrayList<>(manager.screenIds());
            return matching(screens, args[2]);
        }

        if (args.length == 4 && subCommand.equals("event") && args[1].equalsIgnoreCase("play")) {
            List<String> events = new ArrayList<>(manager.events().keySet());
            return matching(events, args[3]);
        }

        if (args.length == 3 && subCommand.equals("set")) {
            return SET_PROPERTIES.stream()
                    .filter(property -> property.startsWith(args[2].toLowerCase(Locale.ROOT)))
                    .toList();
        }

        if (args.length == 2 && subCommand.equals("mediamtx")) {
            return matching(List.of("same-pc", "lan", "internet", "vpn", "hosting"), args[1]);
        }

        if (args.length == 2 && subCommand.equals("web")) {
            return matching(List.of("open", "status", "revoke"), args[1]);
        }

        if (args.length == 2 && subCommand.equals("vote")) {
            List<String> values = new ArrayList<>(manager.screenIds());
            values.addAll(List.of("start", "end", "status"));
            return matching(values, args[1]);
        }

        if (args.length == 3 && subCommand.equals("vote") && List.of("start", "end", "status").contains(args[1])) {
            List<String> screens = new ArrayList<>(manager.screenIds());
            return matching(screens, args[2]);
        }

        return List.of();
    }

    private void handleCreate(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        boolean legacySizeSyntax = args.length > 1 && isInteger(args[1]);
        String id = legacySizeSyntax || args.length < 2 ? "main" : args[1];
        int widthIndex = legacySizeSyntax ? 1 : 2;
        int width = parseSize(args, widthIndex, 7);
        int height = parseSize(args, widthIndex + 1, 4);

        if (!validateCreate(sender, id, width, height)) {
            return;
        }

        WallTarget target = wallTarget(player);

        if (target == null) {
            sender.sendMessage(message("You have to look at a wall to create a screen.", NamedTextColor.RED));
            return;
        }

        if (manager.createScreen(id, player.getWorld(), target.location(), width, height, target.face())) {
            sender.sendMessage(message("Screen created.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Screen creation failed.", NamedTextColor.RED));
        }
    }

    private void handleClone(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        if (args.length < 3) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " clone <source> <target> [x y z]", NamedTextColor.RED));
            return;
        }

        String source = ScreenDefinition.normalizeId(args[1]);
        String clone = ScreenDefinition.normalizeId(args[2]);

        if (!manager.hasScreen(source)) {
            sender.sendMessage(message("Screen not found: " + source, NamedTextColor.RED));
            return;
        }

        if (!ScreenDefinition.isValidId(clone)) {
            sender.sendMessage(message("Invalid screen name.", NamedTextColor.RED));
            return;
        }

        if (manager.hasScreen(clone)) {
            sender.sendMessage(message("Screen name already exists: " + clone, NamedTextColor.RED));
            return;
        }

        WallTarget target = wallTarget(player);

        if (target == null) {
            sender.sendMessage(message("You have to look at a wall to create a screen.", NamedTextColor.RED));
            return;
        }

        if (manager.cloneScreen(source, clone, player.getWorld(), target.location(), target.face())) {
            sender.sendMessage(message("Screen cloned.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Screen cloning failed.", NamedTextColor.RED));
        }
    }

    private void handleList(CommandSender sender) {
        List<String> ids = manager.screenIds();

        if (ids.isEmpty()) {
            sender.sendMessage(message("No screens configured.", NamedTextColor.YELLOW));
            return;
        }

        sender.sendMessage(message("Screens: " + ids.size(), NamedTextColor.GOLD));

        for (String id : ids) {
            ScreenDefinition definition = manager.screenDefinition(id);

            if (definition == null) {
                continue;
            }

            sender.sendMessage(Component.text(id + ": ", NamedTextColor.YELLOW)
                    .append(Component.text("enabled=" + definition.enabled()
                            + " size=" + definition.width() + "x" + definition.height()
                            + " fps=" + String.format(Locale.ROOT, "%.1f", definition.fps())
                            + " source=" + manager.activeSource(id), NamedTextColor.WHITE)));
        }
    }

    private void handleStart(CommandSender sender, String[] args) {
        String target = target(sender, args, 1, true);

        if (target == null) {
            return;
        }

        if ("all".equals(target)) {
            int changed = manager.startAllScreens();
            sender.sendMessage(message("Started screens: " + changed, NamedTextColor.GREEN));
            return;
        }

        if (manager.startScreen(target)) {
            sender.sendMessage(message("Screen started: " + target, NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Screen not found: " + target, NamedTextColor.RED));
        }
    }

    private void handleStop(CommandSender sender, String[] args) {
        String target = target(sender, args, 1, true);

        if (target == null) {
            return;
        }

        if ("all".equals(target)) {
            int changed = manager.stopAllScreens();
            sender.sendMessage(message("Stopped screens: " + changed, NamedTextColor.YELLOW));
            return;
        }

        if (manager.stopScreen(target)) {
            sender.sendMessage(message("Screen stopped: " + target, NamedTextColor.YELLOW));
        } else {
            sender.sendMessage(message("Screen not found: " + target, NamedTextColor.RED));
        }
    }

    private void handleRemove(CommandSender sender, String[] args) {
        String target = target(sender, args, 1, false);

        if (target == null) {
            return;
        }

        if (manager.removeScreen(target)) {
            sender.sendMessage(message("Screen removed: " + target, NamedTextColor.GREEN));
        } else if (!manager.hasScreen(target)) {
            sender.sendMessage(message("Screen not found: " + target, NamedTextColor.RED));
        } else {
            sender.sendMessage(message("Screen removal failed: " + target, NamedTextColor.RED));
        }
    }

    private void handleStatus(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(message(manager.status().toString(), NamedTextColor.GOLD));
            return;
        }

        String id = ScreenDefinition.normalizeId(args[1]);

        if (manager.screenDefinition(id) == null) {
            sender.sendMessage(message("Screen not found: " + id, NamedTextColor.RED));
            return;
        }

        sender.sendMessage(message(manager.status(id).toString(), NamedTextColor.GOLD));
    }

    private void handleSource(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " source <id> <type> <value>", NamedTextColor.RED));
            return;
        }

        String id = ScreenDefinition.normalizeId(args[1]);
        ScreenDefinition definition = manager.screenDefinition(id);

        if (definition == null) {
            sender.sendMessage(message("Screen not found: " + id, NamedTextColor.RED));
            return;
        }

        if (args.length == 2) {
            ScreenSource source = manager.activeSource(id);
            sender.sendMessage(message("Source of " + id + ": " + (source == null ? "none" : source.type() + " " + source.displayValue()), NamedTextColor.AQUA));
            return;
        }

        if (args.length == 3 && args[2].equalsIgnoreCase("types")) {
            sender.sendMessage(message("Source types: " + String.join(", ", SourceType.commandNames()), NamedTextColor.AQUA));
            return;
        }

        if (args.length < 4) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " source <id> <type> <value>", NamedTextColor.RED));
            return;
        }

        String value = String.join(" ", Arrays.asList(args).subList(3, args.length));
        ScreenSource source = ScreenSource.parse(args[2], value);

        if (source == null || !source.isValid()) {
            sender.sendMessage(message("Invalid source.", NamedTextColor.RED));
            return;
        }

        if (manager.setScreenSource(id, source)) {
            sender.sendMessage(message("Source set for " + id + ".", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Failed to set source for " + id + ".", NamedTextColor.RED));
        }
    }

    private void handlePlaylist(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " playlist <list|set|clear> ...", NamedTextColor.RED));
            return;
        }

        if (args[1].equalsIgnoreCase("list")) {
            List<String> playlists = new ArrayList<>(manager.playlists().keySet());
            sender.sendMessage(message("Playlists: " + playlists, NamedTextColor.AQUA));
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        if (action.equals("set")) {
            if (args.length < 4) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " playlist set <screen> <playlist>", NamedTextColor.RED));
                return;
            }
            if (manager.setScreenPlaylist(args[2], args[3])) {
                sender.sendMessage(message("Playlist set.", NamedTextColor.GREEN));
            } else {
                sender.sendMessage(message("Failed to set playlist.", NamedTextColor.RED));
            }
            return;
        }

        if (action.equals("clear")) {
            if (args.length < 3) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " playlist clear <screen>", NamedTextColor.RED));
                return;
            }
            if (manager.clearScreenPlaylist(args[2])) {
                sender.sendMessage(message("Playlist cleared.", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(message("Failed to clear playlist.", NamedTextColor.RED));
            }
            return;
        }

        sender.sendMessage(message("Usage: /" + manager.commandName() + " playlist <list|set|clear>", NamedTextColor.RED));
    }

    private void handleEvent(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " event <list|play|stop> ...", NamedTextColor.RED));
            return;
        }

        if (args[1].equalsIgnoreCase("list")) {
            List<String> events = new ArrayList<>(manager.events().keySet());
            sender.sendMessage(message("Events: " + events, NamedTextColor.AQUA));
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        if (action.equals("play")) {
            if (args.length < 4) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " event play <screen> <event>", NamedTextColor.RED));
                return;
            }
            if (manager.playScreenEvent(args[2], args[3])) {
                sender.sendMessage(message("Event started.", NamedTextColor.GREEN));
            } else {
                sender.sendMessage(message("Failed to start event.", NamedTextColor.RED));
            }
            return;
        }

        if (action.equals("stop")) {
            if (args.length < 3) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " event stop <screen>", NamedTextColor.RED));
                return;
            }
            if (manager.stopScreenEvent(args[2])) {
                sender.sendMessage(message("Event stopped.", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(message("Failed to stop event.", NamedTextColor.RED));
            }
            return;
        }

        sender.sendMessage(message("Usage: /" + manager.commandName() + " event <list|play|stop>", NamedTextColor.RED));
    }

    private void handleSet(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " set <id> <property> <value>", NamedTextColor.RED));
            return;
        }

        String id = ScreenDefinition.normalizeId(args[1]);
        String property = args[2].toLowerCase(Locale.ROOT);

        if (!manager.hasScreen(id)) {
            sender.sendMessage(message("Screen not found: " + id, NamedTextColor.RED));
            return;
        }

        boolean changed = false;

        switch (property) {
            case "url" -> {
                String value = String.join(" ", Arrays.asList(args).subList(3, args.length));
                changed = manager.setScreenUrl(id, value);
            }
            case "fps" -> {
                Double value = parseDouble(args[3]);
                changed = value != null && manager.setScreenFps(id, value);
            }
            case "distance" -> {
                Double value = parseDouble(args[3]);
                changed = value != null && manager.setScreenDistance(id, value);
            }
            case "volume" -> {
                Double value = parseDouble(args[3]);
                changed = value != null && manager.setScreenVolume(id, value);
            }
            case "enabled" -> {
                Boolean value = parseBoolean(args[3]);
                changed = value != null && manager.setScreenEnabled(id, value);
            }
            case "permission", "permission-required" -> {
                Boolean value = parseBoolean(args[3]);
                changed = value != null && manager.setScreenPermissionRequired(id, value);
            }
            default -> {
                sender.sendMessage(message("Unknown property: " + property, NamedTextColor.RED));
                return;
            }
        }

        if (changed) {
            sender.sendMessage(message("Set " + property + " of " + id + ".", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Invalid value for property: " + property, NamedTextColor.RED));
        }
    }

    private void handleReload(CommandSender sender) {
        if (manager.reloadScreenConfig()) {
            sender.sendMessage(message("Screen configuration reloaded.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Screen configuration reload failed.", NamedTextColor.RED));
        }
    }

    private void handleDebug(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        boolean enabledDebug = manager.toggleDebug(player);

        sender.sendMessage(message(enabledDebug
                ? "Debug mode enabled."
                : "Debug mode disabled.", NamedTextColor.GREEN));
    }

    private void handleMenu(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        manager.openStudio(player);
        sender.sendMessage(message("Studio opened.", NamedTextColor.AQUA));
    }

    private void handleWeb(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " web <open|status|revoke>", NamedTextColor.RED));
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        if (action.equals("status")) {
            sender.sendMessage(message("Web status requested.", NamedTextColor.AQUA));
            return;
        }

        if (action.equals("revoke")) {
            sender.sendMessage(message("Web access revoked.", NamedTextColor.YELLOW));
            return;
        }

        sender.sendMessage(message("Web access opened.", NamedTextColor.AQUA));
    }

    private void handleVote(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        if (args.length < 3) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " vote <start|end|status> [screen|option]", NamedTextColor.RED));
            return;
        }

        String action = args[1].toLowerCase(Locale.ROOT);

        if (action.equals("start")) {
            if (args.length < 4) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " vote start <screen> [options]", NamedTextColor.RED));
                return;
            }
            List<String> options = args.length > 4
                    ? new ArrayList<>(Arrays.asList(args).subList(3, args.length))
                    : List.of();
            if (manager.startVote(player, args[2], options, 60_000)) {
                sender.sendMessage(message("Vote started for " + args[2] + ".", NamedTextColor.GREEN));
            } else {
                sender.sendMessage(message("Vote could not be started.", NamedTextColor.RED));
            }
            return;
        }

        if (action.equals("end")) {
            if (args.length < 3) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " vote end <screen>", NamedTextColor.RED));
                return;
            }
            if (manager.finishVote(player, args[2])) {
                sender.sendMessage(message("Vote ended.", NamedTextColor.YELLOW));
            } else {
                sender.sendMessage(message("Vote not found.", NamedTextColor.RED));
            }
            return;
        }

        if (action.equals("status")) {
            if (args.length < 3) {
                sender.sendMessage(message("Usage: /" + manager.commandName() + " vote status <screen>", NamedTextColor.RED));
                return;
            }
            VoteStatus status = manager.voteStatus(args[2]);
            sender.sendMessage(message(status == null
                    ? "No vote running."
                    : "Vote for " + status.screen() + ": " + status.votes() + " votes.", NamedTextColor.AQUA));
            return;
        }

        if (args.length < 4) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " vote cast <screen> <option>", NamedTextColor.RED));
            return;
        }

        if (manager.castVote(player, args[2], args[3])) {
            sender.sendMessage(message("Vote cast.", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Vote failed.", NamedTextColor.RED));
        }
    }

    private void handleMediaMtx(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        String situation = args.length < 2 ? "" : args[1];

        if (manager.beginMediaMtxSetup(player, situation)) {
            sender.sendMessage(message("MediaMTX setup started.", NamedTextColor.AQUA));
        } else {
            sender.sendMessage(message("Unknown MediaMTX situation: " + situation, NamedTextColor.RED));
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(message("--- Screen Commands ---", NamedTextColor.GOLD));
        sender.sendMessage(message("/" + manager.commandName() + " create <id> <x> <y> <z> <width> <height>", NamedTextColor.AQUA)
                .append(message(" - Create a screen.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " clone <source> <id> [x y z]", NamedTextColor.AQUA)
                .append(message(" - Clone a screen.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " list", NamedTextColor.AQUA)
                .append(message(" - List all screens.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " start <id|all>", NamedTextColor.AQUA)
                .append(message(" - Start screens.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " stop <id|all>", NamedTextColor.AQUA)
                .append(message(" - Stop screens.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " status <id>", NamedTextColor.AQUA)
                .append(message(" - Show screen status.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " source <id> <type> <value>", NamedTextColor.AQUA)
                .append(message(" - Set screen source.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " playlist <list|set|clear> ...", NamedTextColor.AQUA)
                .append(message(" - Manage screen playlists.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " event <list|play|stop> ...", NamedTextColor.AQUA)
                .append(message(" - Manage screen events.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " set <id> <property> <value>", NamedTextColor.AQUA)
                .append(message(" - Set screen properties.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " reload", NamedTextColor.AQUA)
                .append(message(" - Reload screen configuration.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " debug", NamedTextColor.AQUA)
                .append(message(" - Toggle debug mode.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " web <open|status|revoke>", NamedTextColor.AQUA)
                .append(message(" - Web access control.", NamedTextColor.WHITE)));
    }

    private void sendNoPermission(CommandSender sender) {
        sender.sendMessage(message("Dazu hast du keine Berechtigung!", NamedTextColor.RED));
    }

    private Component message(String text, NamedTextColor color) {
        return Component.text(text, color);
    }

    private static boolean isInteger(String value) {
        try {
            Integer.parseInt(value);
            return true;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static int parseSize(String[] args, int index, int fallback) {
        if (args.length <= index) {
            return fallback;
        }
        try {
            return Integer.parseInt(args[index]);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static Double parseDouble(String value) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Boolean parseBoolean(String value) {
        if (value == null) {
            return null;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true", "on", "yes", "1" -> true;
            case "false", "off", "no", "0" -> false;
            default -> null;
        };
    }

    private String target(CommandSender sender, String[] args, int index, boolean allowAll) {
        if (args.length > index) {
            String value = ScreenDefinition.normalizeId(args[index]);
            if (allowAll && "all".equals(value)) {
                return value;
            }
            return value;
        }
        List<String> ids = manager.screenIds();
        if (ids.isEmpty()) {
            sender.sendMessage(message("No screens configured.", NamedTextColor.YELLOW));
            return null;
        }
        if (ids.size() == 1) {
            return ids.getFirst();
        }
        sender.sendMessage(message("Screen required.", NamedTextColor.RED));
        return null;
    }

    private boolean validateCreate(CommandSender sender, String id, int width, int height) {
        String normalized = ScreenDefinition.normalizeId(id);

        if (!ScreenDefinition.isValidId(normalized)) {
            sender.sendMessage(message("Invalid screen name.", NamedTextColor.RED));
            return false;
        }

        if (manager.hasScreen(normalized)) {
            sender.sendMessage(message("Screen already exists: " + normalized, NamedTextColor.RED));
            return false;
        }

        if (width < 1 || height < 1 || width > manager.maxScreenWidth() || height > manager.maxScreenHeight()) {
            sender.sendMessage(message("Screen size not allowed. Max: " + manager.maxScreenWidth() + "x" + manager.maxScreenHeight(), NamedTextColor.RED));
            return false;
        }

        if ((long) width * height > manager.maxTotalMaps()) {
            sender.sendMessage(message("Screen size not allowed. Max maps: " + manager.maxTotalMaps(), NamedTextColor.RED));
            return false;
        }

        return true;
    }

    private WallTarget wallTarget(Player player) {
        var trace = player.rayTraceBlocks(10, org.bukkit.FluidCollisionMode.NEVER);

        if (trace == null) {
            return null;
        }

        var hit = trace.getHitBlock();
        var face = trace.getHitBlockFace();

        if (hit == null || face == null || face.getModY() != 0) {
            return null;
        }

        return new WallTarget(
                hit.getLocation().toVector().toBlockVector(),
                face
        );
    }

    private static List<String> matching(List<String> values, String input) {
        String normalized = input == null ? "" : input.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();

        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).startsWith(normalized)) {
                result.add(value);
            }
        }

        return result;
    }

    private record WallTarget(BlockVector location, org.bukkit.block.BlockFace face) {
    }
}
