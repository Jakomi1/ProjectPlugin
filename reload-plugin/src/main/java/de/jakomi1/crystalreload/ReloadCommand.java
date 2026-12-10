package de.jakomi1.crystalreload;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class ReloadCommand implements CommandExecutor, TabCompleter {

    private static final int COUNTDOWN_SECONDS = 5;

    private final CrystalReloadPlugin plugin;
    private final ReloadManager manager;

    public ReloadCommand(CrystalReloadPlugin plugin, ReloadManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("crystalreload.reload")) {
            sender.sendMessage(Component.text("Dazu hast du keine Berechtigung.", NamedTextColor.RED));
            return true;
        }
        if (manager.isReloadInProgress()) {
            sender.sendMessage(Component.text("Ein Reload läuft bereits...", NamedTextColor.RED));
            return true;
        }

        String pluginName = args.length >= 1 ? args[0] : "Crystalblock3";
        Boolean announceTitle = args.length >= 2 ? parseBoolean(args[1]) : Boolean.TRUE;
        Boolean freezePlayers = args.length >= 3 ? parseBoolean(args[2]) : Boolean.TRUE;

        if (args.length >= 2 && announceTitle == null) {
            sender.sendMessage(Component.text("Ungültiger Wert für announceReloadAsTitle: " + args[1] + " (erwartet true/false)", NamedTextColor.RED));
            return true;
        }
        if (args.length >= 3 && freezePlayers == null) {
            sender.sendMessage(Component.text("Ungültiger Wert für freezePlayers: " + args[2] + " (erwartet true/false)", NamedTextColor.RED));
            return true;
        }

        Plugin target = Bukkit.getPluginManager().getPlugin(pluginName);
        if (target == null) {
            target = Arrays.stream(Bukkit.getPluginManager().getPlugins())
                    .filter(p -> p.getName().equalsIgnoreCase(pluginName))
                    .findFirst().orElse(null);
        }
        if (target == null) {
            sender.sendMessage(Component.text("Plugin nicht gefunden/geladen: " + pluginName, NamedTextColor.RED));
            return true;
        }
        if (target == plugin) {
            sender.sendMessage(Component.text("CrystalReload kann sich nicht selbst hot-reloaden.", NamedTextColor.RED));
            return true;
        }

        File staged = manager.findStagedJar(target.getName());
        if (staged == null) {
            sender.sendMessage(Component.text("Keine neue Jar für '" + target.getName() + "' in plugins/.reload gefunden.", NamedTextColor.RED));
            sender.sendMessage(Component.text("Lege die neue Jar in den Ordner plugins/.reload und versuche es erneut.", NamedTextColor.GRAY));
            return true;
        }

        if (!manager.beginReload()) {
            sender.sendMessage(Component.text("Ein Reload läuft bereits...", NamedTextColor.RED));
            return true;
        }

        final Plugin targetPlugin = target;
        final String targetName = targetPlugin.getName();
        final boolean doAnnounce = announceTitle;
        final boolean doFreeze = freezePlayers;

        sender.sendMessage(Component.text(targetName + " wird neu geladen... (Quelle: " + staged.getName() + ")", NamedTextColor.GRAY));
        if (doFreeze) manager.freezeAndCloseInventories();
        broadcast(Component.text(targetName + " wird neu geladen...", NamedTextColor.GRAY));

        for (int i = 0; i <= COUNTDOWN_SECONDS; i++) {
            final int tick = i;
            Bukkit.getGlobalRegionScheduler().runDelayed(plugin, scheduledTask -> tick(targetName, tick, doAnnounce), i * 20L);
        }

        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, scheduledTask -> {
            try {
                ReloadManager.ReloadResult result = manager.reload((org.bukkit.plugin.java.JavaPlugin) targetPlugin);
                if (result.success()) broadcast(Component.text(result.message(), NamedTextColor.GREEN));
                else broadcast(Component.text("Reload fehlgeschlagen: " + result.message(), NamedTextColor.RED));
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fehler beim Reload von " + targetName, t);
                broadcast(Component.text("Reload fehlgeschlagen: " + t.getMessage(), NamedTextColor.RED));
            } finally {
                if (doFreeze) manager.unfreezeAll();
                manager.endReload();
            }
        }, COUNTDOWN_SECONDS * 20L + 2L);

        return true;
    }

    private void tick(String targetName, int tick, boolean announceTitle) {
        int remaining = COUNTDOWN_SECONDS - tick;
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(plugin, scheduledTask -> notifyPlayer(player, targetName, remaining, announceTitle), null);
        }
    }

    private void notifyPlayer(Player player, String targetName, int remaining, boolean announceTitle) {
        if (!player.isOnline()) return;
        if (remaining > 0) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.2f);
            if (announceTitle) {
                player.showTitle(Title.title(countdownComponent(remaining), Component.text(targetName + " Reload", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(100))));
            } else {
                player.sendActionBar(Component.text(targetName + " Reload in " + remaining + "...", NamedTextColor.GRAY));
            }
            return;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        if (announceTitle) {
            player.showTitle(Title.title(Component.text("Reload", NamedTextColor.RED), Component.text(targetName, NamedTextColor.GRAY),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(800), Duration.ofMillis(200))));
        } else {
            player.sendActionBar(Component.text(targetName + " wird jetzt neu geladen...", NamedTextColor.RED));
        }
    }

    private static Component countdownComponent(int remaining) {
        return switch (remaining) {
            case 5 -> Component.text("5", NamedTextColor.DARK_GREEN);
            case 4 -> Component.text("4", NamedTextColor.GREEN);
            case 3 -> Component.text("3", NamedTextColor.YELLOW);
            case 2 -> Component.text("2", NamedTextColor.GOLD);
            case 1 -> Component.text("1", NamedTextColor.RED);
            default -> Component.text(String.valueOf(remaining), NamedTextColor.GRAY);
        };
    }

    private static void broadcast(Component message) {
        Bukkit.broadcast(message);
        Bukkit.getConsoleSender().sendMessage(message);
    }

    private static Boolean parseBoolean(String value) {
        if (value == null) return null;
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true", "yes", "on", "1" -> Boolean.TRUE;
            case "false", "no", "off", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("crystalreload.reload")) return List.of();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return Arrays.stream(Bukkit.getPluginManager().getPlugins())
                    .map(Plugin::getName)
                    .filter(name -> !name.equalsIgnoreCase(plugin.getName()))
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(Comparator.naturalOrder())
                    .collect(Collectors.toList());
        }
        if (args.length == 2 || args.length == 3) {
            String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>();
            for (String opt : List.of("true", "false")) if (opt.startsWith(prefix)) options.add(opt);
            return options;
        }
        return List.of();
    }
}
