package de.jakomi1.project.advancement;

import de.jakomi1.permission.Role;
import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

public final class AdvancementManager implements Manager {

    private static final Set<GameMode> DEFAULT_BLOCKED_GAME_MODES =
            EnumSet.of(GameMode.CREATIVE, GameMode.SPECTATOR);

    private final ProjectServer server;
    private final Set<GameMode> blockedGameModes = EnumSet.noneOf(GameMode.class);
    private final Set<String> blockedRoles = new LinkedHashSet<>();

    private Role minimumRole;
    private AdvancementListener listener;
    private boolean enabled;

    public AdvancementManager(ProjectServer server) {
        this.server = server;
        this.blockedGameModes.addAll(DEFAULT_BLOCKED_GAME_MODES);
    }

    @Override
    public AdvancementManager enable() {
        if (enabled) {
            return this;
        }

        enabled = true;

        listener = new AdvancementListener(this);
        listener.register(server.plugin());

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        if (listener != null) {
            listener.unregister();
            listener = null;
        }
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public boolean defaultState() {
        return false;
    }

    public ProjectServer server() {
        return server;
    }

    public AdvancementManager blockedGameModes(GameMode... gameModes) {
        blockedGameModes.clear();

        if (gameModes != null) {
            for (GameMode gameMode : gameModes) {
                if (gameMode != null) {
                    blockedGameModes.add(gameMode);
                }
            }
        }

        return this;
    }

    public Set<GameMode> blockedGameModes() {
        return Set.copyOf(blockedGameModes);
    }

    public AdvancementManager blockedRoles(Role... roles) {
        blockedRoles.clear();

        if (roles != null) {
            for (Role role : roles) {
                if (role != null) {
                    blockedRoles.add(role.name());
                }
            }
        }

        return this;
    }

    public AdvancementManager minimumRole(Role minimumRole) {
        this.minimumRole = minimumRole;
        return this;
    }

    public Role minimumRole() {
        return minimumRole;
    }

    public Set<String> blockedRoles() {
        return Set.copyOf(blockedRoles);
    }

    public boolean shouldBlock(Player player) {
        if (player == null) {
            return false;
        }

        if (blockedGameModes.contains(player.getGameMode())) {
            return true;
        }

        Role role = server.permissions().roleOf(player.getUniqueId());

        if (blockedRoles.contains(role.name())) {
            return true;
        }

        if (minimumRole != null && !role.inherits(minimumRole)) {
            return true;
        }

        return false;
    }
}