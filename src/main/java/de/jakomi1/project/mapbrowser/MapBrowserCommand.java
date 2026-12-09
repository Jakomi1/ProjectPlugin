package de.jakomi1.project.mapbrowser;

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
 * Command which is handled by the {@link MapBrowserManager}.
 * <p>
 * The command itself is a plain dispatcher which maps the sub commands of the
 * map browser onto the manager api.
 */
public final class MapBrowserCommand implements CustomCommand {

    private static final List<String> SUBCOMMANDS = List.of(
            "create", "list", "remove", "modify", "near", "input", "keys", "click", "executejs"
    );

    private final MapBrowserManager manager;

    public MapBrowserCommand(MapBrowserManager manager) {
        this.manager = manager;
    }

    @Override
    public String name() {
        return manager.commandName();
    }

    @Override
    public String description() {
        return "Browser-Displays steuern";
    }

    @Override
    public String usage() {
        return "/" + manager.commandName() + " <create|list|remove|modify|near|input|keys|executejs>";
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
            case "list" -> handleList(sender);
            case "remove" -> handleRemove(sender, args);
            case "modify" -> handleModify(sender, args);
            case "near" -> handleNear(sender);
            case "input" -> handleInput(sender, args);
            case "keys" -> handleKeys(sender, args);
            case "click" -> handleClick(sender, args);
            case "executejs" -> handleExecuteJs(sender, args);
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

        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            return SUBCOMMANDS.stream()
                    .filter(subCommand -> manager.canUse(sender, subCommand))
                    .filter(subCommand -> subCommand.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2 && subCommand.equals("create")) {
            return List.of("<x>", "<y>", "<z>", "<url>", "[width]", "[height]");
        }

        if (args.length == 2 && List.of("remove", "modify", "input", "keys", "click", "executejs").contains(subCommand)) {
            return matching(manager.displayIds().stream().map(String::valueOf).toList(), args[1]);
        }

        if (args.length == 2 && subCommand.equals("near")) {
            return List.of("<distance>");
        }

        if (subCommand.equals("modify")) {
            if (args.length < 3) {
                return List.of("<id>", "<property>");
            }
            if (args.length == 3) {
                return List.of("<id>", "url", "refresh", "pos", "size", "scale");
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("pos")) {
                return List.of("<x>", "<y>", "<z>");
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("size")) {
                return List.of("<width>", "<height>");
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("scale")) {
                return List.of("<scale>");
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("url")) {
                return List.of("<url>");
            }
            if (args.length == 3 && args[2].equalsIgnoreCase("refresh")) {
                return List.of();
            }
            return List.of();
        }

        if (subCommand.equals("keys")) {
            if (args.length == 3) {
                return KeyMap.getKeyNames().stream()
                        .filter(key -> key.toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT)))
                        .toList();
            }
            if (args.length == 4) {
                return List.of("pressDown", "pressUp", "click");
            }
            return List.of();
        }

        if (subCommand.equals("executejs")) {
            if (args.length == 3) {
                return List.of("<code|path.js>");
            }
            return List.of();
        }

        if (subCommand.equals("click")) {
            if (args.length == 3) {
                return List.of("<x 0..1>");
            }
            if (args.length == 4) {
                return List.of("<y 0..1>");
            }
            if (args.length == 5) {
                return List.of("left", "right", "middle");
            }
            return List.of();
        }

        return List.of();
    }

    private void handleCreate(CommandSender sender, String[] args) {
        if (args.length < 5) {
            sender.sendMessage(message("Usage: /" + manager.commandName() + " create <x> <y> <z> <url> [width] [height]", NamedTextColor.RED));
            return;
        }

        double x;
        double y;
        double z;

        try {
            x = Double.parseDouble(args[1]);
            y = Double.parseDouble(args[2]);
            z = Double.parseDouble(args[3]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid coordinates.", NamedTextColor.RED));
            return;
        }

        String url = args[4];
        int width = args.length > 5 ? parseInt(args[5], 1) : 1;
        int height = args.length > 6 ? parseInt(args[6], 1) : 1;

        if (width < 1 || height < 1) {
            sender.sendMessage(message("Width and height must be positive.", NamedTextColor.RED));
            return;
        }

        BlockVector location = new BlockVector((int) Math.round(x), (int) Math.round(y), (int) Math.round(z));

        int id = manager.create(sender, url, location, width, height);

        if (id < 0) {
            sender.sendMessage(message("Failed to create map display.", NamedTextColor.RED));
            return;
        }

        sender.sendMessage(message("Map display #" + id + " created.", NamedTextColor.GREEN));
    }

    private void handleList(CommandSender sender) {
        List<Integer> ids = manager.displayIds();

        if (ids.isEmpty()) {
            sender.sendMessage(message("No active map displays found.", NamedTextColor.YELLOW));
            return;
        }

        sender.sendMessage(message("--- Active Map Displays ---", NamedTextColor.GOLD));

        for (int id : ids) {
            var display = manager.display(id);

            if (display == null) {
                continue;
            }

            sender.sendMessage(
                    Component.text("#" + display.id() + ": ", NamedTextColor.YELLOW)
                            .append(Component.text(display.url(), NamedTextColor.WHITE))
                            .append(Component.text("\n    at (", NamedTextColor.GRAY))
                            .append(Component.text(display.location().getBlockX() + ", "
                                    + display.location().getBlockY() + ", "
                                    + display.location().getBlockZ(), NamedTextColor.GREEN))
                            .append(Component.text(") Size: ", NamedTextColor.GRAY))
                            .append(Component.text(display.width() + "x" + display.height(), NamedTextColor.AQUA))
                            .append(Component.text(" | Viewers: " + display.viewers().size(), NamedTextColor.GRAY))
            );
        }
    }

    private void handleRemove(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        if (manager.remove(id)) {
            sender.sendMessage(message("Successfully removed map display #" + id + ".", NamedTextColor.GREEN));
        } else {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
        }
    }

    private void handleModify(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        var display = manager.display(id);

        if (display == null) {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
            return;
        }

        if (args.length < 3) {
            sendUsageHint(sender);
            return;
        }

        String property = args[2].toLowerCase(Locale.ROOT);

        switch (property) {
            case "refresh" -> {
                if (manager.refresh(id)) {
                    sender.sendMessage(message("Refreshed display #" + display.id(), NamedTextColor.GREEN));
                }
            }
            case "url" -> {
                if (args.length != 4) {
                    sender.sendMessage(message("Usage: /" + manager.commandName() + " modify " + display.id() + " url <new_url>", NamedTextColor.RED));
                    return;
                }

                if (manager.setUrl(id, args[3])) {
                    sender.sendMessage(message("Set URL for display #" + display.id() + " to " + args[3], NamedTextColor.GREEN));
                }
            }
            case "pos" -> {
                if (args.length != 6) {
                    sender.sendMessage(message("Usage: /" + manager.commandName() + " modify " + display.id() + " pos <x> <y> <z>", NamedTextColor.RED));
                    return;
                }

                try {
                    double x = Double.parseDouble(args[3]);
                    double y = Double.parseDouble(args[4]);
                    double z = Double.parseDouble(args[5]);

                    if (manager.move(id, new BlockVector(
                            (int) Math.round(x),
                            (int) Math.round(y),
                            (int) Math.round(z)
                    ))) {
                        sender.sendMessage(message("Display #" + display.id() + " moved.", NamedTextColor.GREEN));
                    }
                } catch (NumberFormatException exception) {
                    sender.sendMessage(message("Invalid coordinates provided.", NamedTextColor.RED));
                }
            }
            case "size" -> {
                if (args.length != 5) {
                    sender.sendMessage(message("Usage: /" + manager.commandName() + " modify " + display.id() + " size <width> <height>", NamedTextColor.RED));
                    return;
                }

                int width = parseInt(args[3], -1);
                int height = parseInt(args[4], -1);

                if (width < 1 || height < 1) {
                    sender.sendMessage(message("Width and height must be positive.", NamedTextColor.RED));
                    return;
                }

                if (manager.resize(id, width, height)) {
                    sender.sendMessage(message("Display #" + display.id() + " resized.", NamedTextColor.GREEN));
                }
            }
            case "scale" -> {
                if (args.length != 4) {
                    sender.sendMessage(message("Usage: /" + manager.commandName() + " modify " + display.id() + " scale <newScale>", NamedTextColor.RED));
                    return;
                }

                int scale = parseInt(args[3], -1);

                if (scale < 1) {
                    sender.sendMessage(message("Scale must be >= 1.", NamedTextColor.RED));
                    return;
                }

                if (manager.scale(id, scale)) {
                    sender.sendMessage(message("Display #" + display.id() + " scaled.", NamedTextColor.GREEN));
                }
            }
            default -> sender.sendMessage(message("Unknown property. Use: url, devtools, pos, size, refresh, scale.", NamedTextColor.RED));
        }
    }

    private void handleNear(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("This command can only be used by a player.", NamedTextColor.RED));
            return;
        }

        var display = manager.findNearest(player, 32.0);

        if (display == null) {
            sender.sendMessage(message("No displays found nearby.", NamedTextColor.YELLOW));
            return;
        }

        sender.sendMessage(
                Component.text("Nearest display is #", NamedTextColor.GREEN)
                        .append(Component.text(String.valueOf(display.id()), NamedTextColor.WHITE))
        );
    }

    private void handleInput(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        var display = manager.display(id);

        if (display == null) {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
            return;
        }

        if (args.length < 3) {
            sendUsageHint(sender);
            return;
        }

        String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));

        if (manager.sendInput(id, text)) {
            sender.sendMessage(message("Sent input to display #" + id, NamedTextColor.GREEN));
        }
    }

    private void handleKeys(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        var display = manager.display(id);

        if (display == null) {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
            return;
        }

        Integer keyCode = KeyMap.getKeyCode(args[2]);

        if (keyCode == null) {
            sender.sendMessage(message("Unknown key: " + args[2], NamedTextColor.RED));
            return;
        }

        String action = args[3].toLowerCase(Locale.ROOT);

        if (!List.of("pressdown", "pressup", "click").contains(action)) {
            sender.sendMessage(message("Invalid action. Use: pressDown, pressUp, or click.", NamedTextColor.RED));
            return;
        }

        if (manager.sendKey(id, args[2], action)) {
            sender.sendMessage(message("Sent key '" + args[2].toUpperCase() + "' (" + action + ") to display #" + id, NamedTextColor.GREEN));
        }
    }

    private void handleClick(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        var display = manager.display(id);

        if (display == null) {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
            return;
        }

        double x;
        double y;

        try {
            x = Double.parseDouble(args[2]);
            y = Double.parseDouble(args[3]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid position. Use values between 0 and 1.", NamedTextColor.RED));
            return;
        }

        String button = args.length > 4 ? args[4].toLowerCase(Locale.ROOT) : "left";

        if (!List.of("left", "right", "middle").contains(button)) {
            sender.sendMessage(message("Invalid button. Use: left, right, or middle.", NamedTextColor.RED));
            return;
        }

        if (manager.click(id, x, y, button)) {
            sender.sendMessage(message("Clicked display #" + id + " (" + button + ").", NamedTextColor.GREEN));
        }
    }

    private void handleExecuteJs(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sendUsageHint(sender);
            return;
        }

        int id;

        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage(message("Invalid ID format. It must be a number.", NamedTextColor.RED));
            return;
        }

        var display = manager.display(id);

        if (display == null) {
            sender.sendMessage(message("Map display with ID #" + id + " not found.", NamedTextColor.RED));
            return;
        }

        if (args.length < 3) {
            sendUsageHint(sender);
            return;
        }

        if (manager.executeJavaScript(id, String.join(" ", Arrays.copyOfRange(args, 2, args.length)))) {
            sender.sendMessage(message("Executed JavaScript on display #" + id, NamedTextColor.GREEN));
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(message("--- MapBrowser Help ---", NamedTextColor.GOLD));
        sender.sendMessage(message("/" + manager.commandName() + " create <x> <y> <z> <url> [w] [h]", NamedTextColor.AQUA)
                .append(message(" - Create a browser display.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " list", NamedTextColor.AQUA)
                .append(message(" - List all active displays.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " remove <id>", NamedTextColor.AQUA)
                .append(message(" - Remove a display by its ID.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " modify <id> <prop> [val]", NamedTextColor.AQUA)
                .append(message(" - Modify a display (url, pos, size, scale, refresh).", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " near", NamedTextColor.AQUA)
                .append(message(" - Find the nearest display.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " input <id> <text>", NamedTextColor.AQUA)
                .append(message(" - Send text input to a display.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " keys <id> <key> <action>", NamedTextColor.AQUA)
                .append(message(" - Send a key event to a display.", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " click <id> <x> <y> [button]", NamedTextColor.AQUA)
                .append(message(" - Click at a relative position (0..1).", NamedTextColor.WHITE)));
        sender.sendMessage(message("/" + manager.commandName() + " executeJs <id> <code|path.js>", NamedTextColor.AQUA)
                .append(message(" - Execute JavaScript on a display.", NamedTextColor.WHITE)));
    }

    private void sendUsageHint(CommandSender sender) {
        sender.sendMessage(message("Usage: /" + manager.commandName() + " <subcommand>", NamedTextColor.RED));
    }

    private void sendNoPermission(CommandSender sender) {
        sender.sendMessage(message("Dazu hast du keine Berechtigung!", NamedTextColor.RED));
    }

    private Component message(String text, NamedTextColor color) {
        return Component.text(text, color);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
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
}
