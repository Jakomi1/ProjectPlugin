package de.jakomi1.project.combat;

import de.jakomi1.listener.EventListener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class CombatListener extends EventListener {

    private final CombatManager combat;

    public CombatListener(CombatManager combat) {
        this.combat = combat;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        combat.refresh(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        combat.handleQuit(event.getPlayer());
    }
}
