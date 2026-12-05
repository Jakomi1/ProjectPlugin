package de.jakomi1.project.interact;

import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import org.bukkit.Material;
import org.bukkit.entity.ItemFrame;

public final class InteractManager implements Manager {

    private final ProjectServer server;

    private Material tool = Material.SHEARS;
    private boolean requireSneaking = true;
    private boolean toggleFixed = true;
    private boolean toggleVisible = true;

    private boolean enabled;
    private InteractListener listener;

    public InteractManager(ProjectServer server) {
        this.server = server;
    }

    @Override
    public InteractManager enable() {
        if (enabled) return this;

        enabled = true;

        listener = new InteractListener(this);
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

    public InteractManager tool(Material tool) {
        this.tool = tool == null ? Material.SHEARS : tool;
        return this;
    }

    public Material tool() {
        return tool;
    }

    public InteractManager requireSneaking(boolean requireSneaking) {
        this.requireSneaking = requireSneaking;
        return this;
    }

    public boolean requireSneaking() {
        return requireSneaking;
    }

    public InteractManager toggleFixed(boolean toggleFixed) {
        this.toggleFixed = toggleFixed;
        return this;
    }

    public boolean toggleFixed() {
        return toggleFixed;
    }

    public InteractManager toggleVisible(boolean toggleVisible) {
        this.toggleVisible = toggleVisible;
        return this;
    }

    public boolean toggleVisible() {
        return toggleVisible;
    }

    public boolean toggle(ItemFrame frame) {
        if (frame == null) return false;

        boolean changed = false;

        if (toggleFixed) {
            frame.setFixed(!frame.isFixed());
            changed = true;
        }

        if (toggleVisible) {
            frame.setVisible(!frame.isVisible());
            changed = true;
        }

        return changed;
    }
}
