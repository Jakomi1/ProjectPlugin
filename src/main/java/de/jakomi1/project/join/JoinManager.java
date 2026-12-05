package de.jakomi1.project.join;

import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class JoinManager implements Manager {

    private final ProjectServer server;
    private final List<Consumer<Player>> joinHandlers = new ArrayList<>();
    private final List<Consumer<Player>> quitHandlers = new ArrayList<>();

    private boolean enabled;
    private JoinListener listener;

    public JoinManager(ProjectServer server) {
        this.server = server;
    }

    @Override
    public JoinManager enable() {
        if (enabled) return this;

        enabled = true;

        listener = new JoinListener(this);
        listener.register(server.plugin());

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) return;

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

    public JoinManager onJoin(Consumer<Player> handler) {
        if (handler != null) {
            joinHandlers.add(handler);
        }

        return this;
    }

    public JoinManager onQuit(Consumer<Player> handler) {
        if (handler != null) {
            quitHandlers.add(handler);
        }

        return this;
    }

    public void handleJoin(Player player) {
        if (player == null) return;

        for (Consumer<Player> handler : joinHandlers) {
            handler.accept(player);
        }

        applyJoinDefaults(player);
    }

    public void handleQuit(Player player) {
        if (player == null) return;

        for (Consumer<Player> handler : quitHandlers) {
            handler.accept(player);
        }

        applyQuitDefaults(player);
    }

    private void applyJoinDefaults(Player player) {
        if (server.permissions().isEnabled()) {
            server.permissions().apply(player);
        }

        if (server.tab().isEnabled()) {
            server.tab().update(player);
        }

        if (server.nametags().isEnabled()) {
            server.nametags().requestSync();
        }

        if (server.playtime().isEnabled()) {
            server.playtime().track(player);
        }
    }

    private void applyQuitDefaults(Player player) {
        if (server.playtime().isEnabled()) {
            server.playtime().saveNow(player);
        }

        if (server.nametags().isEnabled()) {
            server.nametags().requestSync();
        }
    }
}
