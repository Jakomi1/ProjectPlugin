package de.jakomi1.command;

import de.jakomi1.project.ProjectPlugin;
import de.jakomi1.project.Registerable;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public interface CustomCommand extends CommandExecutor, TabCompleter, Registerable {

    Map<CustomCommand, Command> REGISTERED_COMMANDS =
            Collections.synchronizedMap(new WeakHashMap<>());

    String name();

    default String description() {
        return name() + "-command";
    }

    default String usage() {
        return "/" + name();
    }

    default String permission() {
        return "";
    }

    default PermissionDefault permissionDefault() {
        return null;
    }

    default boolean canUse(@NotNull CommandSender sender) {
        String permission = permission();

        return permission == null
                || permission.isEmpty()
                || sender.hasPermission(permission);
    }

    default String generatedPermission(ProjectPlugin plugin) {
        return plugin.getName().toLowerCase()
                + ".command."
                + name().toLowerCase();
    }

    default List<String> aliases() {
        return Collections.emptyList();
    }

    default void sendUsage(@NotNull CommandSender sender) {
        sender.sendMessage(Component.text(usage(), NamedTextColor.RED));
    }

    default boolean requireArgs(@NotNull CommandSender sender, @NotNull String[] args, int required) {
        if (args.length >= required) return true;

        sendUsage(sender);
        return false;
    }

    @Override
    boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    );

    @Override
    default @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        return Collections.emptyList();
    }

    @Override
    default void register(ProjectPlugin plugin) {
        
        unregister(plugin);

        CommandMap commandMap = getCommandMap(plugin);

        if (commandMap == null) {
            plugin.getLogger()
                    .warning("CommandMap konnte nicht gefunden werden!");
            return;
        }

        String permission = permission();

        if (permissionDefault() != null) {
            if (permission.isEmpty()) {
                permission = generatedPermission(plugin);
            }

            if (Bukkit.getPluginManager().getPermission(permission) == null) {
                Bukkit.getPluginManager().addPermission(
                        new Permission(
                                permission,
                                permissionDefault()
                        )
                );
            }
        }

        removeStaleRegistration(commandMap, plugin);

        Command dynamicCommand = getCommand(permission);

        commandMap.register(
                plugin.getName(),
                dynamicCommand
        );

        REGISTERED_COMMANDS.put(this, dynamicCommand);
    }

    private void removeStaleRegistration(CommandMap commandMap, ProjectPlugin plugin) {
        Map<String, Command> knownCommands = commandMap.getKnownCommands();

        if (knownCommands == null) {
            return;
        }

        String namespaced = (plugin.getName() + ":" + name()).toLowerCase();
        Command previous = knownCommands.get(namespaced);

        if (previous == null) {
            return;
        }

        previous.unregister(commandMap);

        try {
            knownCommands.values().removeIf(command -> command == previous);
        } catch (RuntimeException ignored) {
            
        }
    }

    default void unregister(ProjectPlugin plugin) {
        Command registered = REGISTERED_COMMANDS.remove(this);

        if (registered == null) {
            return;
        }

        CommandMap commandMap = getCommandMap(plugin);

        if (commandMap == null) {
            return;
        }

        registered.unregister(commandMap);

        Map<String, Command> knownCommands = commandMap.getKnownCommands();

        if (knownCommands != null) {
            
            try {
                knownCommands.values().removeIf(command -> command == registered);
            } catch (RuntimeException ignored) {
                
            }
        }
    }

    private @NotNull Command getCommand(String permission) {

        Command dynamicCommand = new Command(
                name(),
                description(),
                usage(),
                aliases()
        ) {

            @Override
            public boolean execute(
                    @NotNull CommandSender sender,
                    @NotNull String label,
                    String[] args
            ) {

                if (!CustomCommand.this.canUse(sender)) {
                    return true;
                }

                return CustomCommand.this.onCommand(
                        sender,
                        this,
                        label,
                        args
                );
            }

            @Override
            public boolean testPermissionSilent(@NotNull CommandSender target) {
                return CustomCommand.this.canUse(target);
            }

            @Override
            public @NotNull List<String> tabComplete(
                    @NotNull CommandSender sender,
                    @NotNull String alias,
                    String[] args
            ) {

                List<String> result = CustomCommand.this.onTabComplete(
                        sender,
                        this,
                        alias,
                        args
                );

                return result != null
                        ? result
                        : Collections.emptyList();
            }
        };

        if (permission != null && !permission.isEmpty()) {
            dynamicCommand.setPermission(permission);
        }
        return dynamicCommand;
    }

    private static CommandMap getCommandMap(ProjectPlugin plugin) {

        try {
            return Bukkit.getCommandMap();
        } catch (NoSuchMethodError | UnsupportedOperationException ignored) {
        }

        try {
            Field field = Bukkit.getServer()
                    .getClass()
                    .getDeclaredField("commandMap");

            field.setAccessible(true);

            return (CommandMap) field.get(Bukkit.getServer());

        } catch (Exception exception) {

            plugin.getLogger()
                    .warning("CommandMap konnte nicht geladen werden!");

            return null;
        }
    }
}
