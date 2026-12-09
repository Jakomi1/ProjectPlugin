package de.jakomi1.project.screen;

import de.jakomi1.listener.EventListener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.world.ChunkLoadEvent;

/**
 * Removes stale screen entities when a chunk is loaded.
 * <p>
 * Screen frames are tagged with the owning screen id. If the plugin crashed,
 * was reloaded or a screen moved, old frames can survive in chunks which were
 * not loaded at that moment. This listener guarantees that such leftovers are
 * cleaned up as soon as the chunk becomes visible again, while frames tracked
 * by an active display are kept.
 */
public final class ScreenEntityListener extends EventListener {

    private final ScreenManager manager;

    public ScreenEntityListener(ScreenManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        manager.cleanupChunk(event.getChunk());
    }
}
