package de.jakomi1.project.respawn;

import de.jakomi1.listener.EventListener;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;

public final class RespawnListener extends EventListener {

    private final RespawnManager manager;

    public RespawnListener(RespawnManager manager) {
        this.manager = manager;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBedEnter(PlayerBedEnterEvent event) {
        if (event.isCancelled()) return;

        manager.remember(event.getPlayer(), event.getBed());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getPlayer().getInventory().getItemInMainHand().getType() != Material.FLINT_AND_STEEL) return;

        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.RESPAWN_ANCHOR) return;

        Player player = event.getPlayer();
        manager.remember(player, block);

        manager.server().combat().trackAnchor(player, block);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();

        if (event.isBedSpawn() || event.isAnchorSpawn()) {
            manager.remember(player, event.getRespawnLocation());
            return;
        }

        if (event.isMissingRespawnBlock()) {
            manager.forget(player);
        }

        Location respawn = event.getRespawnLocation();
        Location override = manager.applyRespawn(player, respawn);

        if (override != null) {
            event.setRespawnLocation(override);
        }
    }
}
