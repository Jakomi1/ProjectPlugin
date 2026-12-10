package de.jakomi1.crystalreload;

import org.bukkit.plugin.java.JavaPlugin;

public final class CrystalReloadPlugin extends JavaPlugin {

    private ReloadManager reloadManager;

    @Override
    public void onEnable() {
        this.reloadManager = new ReloadManager(this);
        this.reloadManager.registerFreezeListener();

        ReloadCommand command = new ReloadCommand(this, reloadManager);
        var cmd = getCommand("reload");
        if (cmd != null) {
            cmd.setExecutor(command);
            cmd.setTabCompleter(command);
        } else {
            getLogger().severe("Command 'reload' nicht in paper-plugin.yml gefunden.");
        }

        getLogger().info("CrystalReload aktiviert. /reload <Plugin> <announceTitle:true|false> <freezePlayers:true|false>");
    }

    @Override
    public void onDisable() {
        if (reloadManager != null && !reloadManager.isReloadInProgress()) {
            reloadManager.unfreezeAll();
        }
    }

    public ReloadManager reloadManager() {
        return reloadManager;
    }
}
