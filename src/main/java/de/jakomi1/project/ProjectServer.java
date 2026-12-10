package de.jakomi1.project;

import de.jakomi1.database.table.GlobalSettingsTable;
import de.jakomi1.database.table.SkinTable;
import de.jakomi1.biome.BiomeManager;
import de.jakomi1.dimension.DimensionManager;
import de.jakomi1.project.chat.ChatManager;
import de.jakomi1.project.combat.CombatManager;
import de.jakomi1.project.commandlog.CommandLogManager;
import de.jakomi1.project.connection.ServerDialogManager;
import de.jakomi1.project.advancement.AdvancementManager;
import de.jakomi1.project.betterban.BetterBanManager;
import de.jakomi1.project.ecsee.EcseeManager;
import de.jakomi1.project.invsee.InvseeManager;
import de.jakomi1.project.interact.InteractManager;
import de.jakomi1.project.join.JoinManager;
import de.jakomi1.project.link.LinkManager;
import de.jakomi1.project.nickname.NicknameManager;
import de.jakomi1.project.pearl.PearlFixManager;
import de.jakomi1.project.terms.TermsManager;
import de.jakomi1.permission.RoleManager;
import de.jakomi1.project.ping.ServerPing;
import de.jakomi1.project.playtime.PlaytimeManager;
import de.jakomi1.project.report.ReportManager;
import de.jakomi1.project.reload.ReloadManager;
import de.jakomi1.project.respawn.RespawnManager;
import de.jakomi1.project.silent.SilentManager;
import de.jakomi1.project.worldcycle.WorldCycleManager;
import de.jakomi1.region.RegionProtection;
import de.jakomi1.scheduler.Scheduler;
import de.jakomi1.project.scoreboard.ScoreboardManager;
import de.jakomi1.project.sidebar.SidebarManager;
import de.jakomi1.project.bossbar.BossBarManager;
import de.jakomi1.project.skin.SkinManager;
import de.jakomi1.project.state.StateManager;
import de.jakomi1.project.tab.NametagManager;
import de.jakomi1.project.tab.TabManager;
import de.jakomi1.project.team.TeamManager;
import de.jakomi1.project.whitelist.WhitelistManager;
import de.jakomi1.project.mapbrowser.MapBrowserManager;
import de.jakomi1.project.screen.MapScreenEngine;
import de.jakomi1.project.screen.ScreenManager;
import de.jakomi1.project.sound.SimpleVoiceChatSupport;
import de.jakomi1.project.sound.SoundBridge;
import de.jakomi1.project.sound.SoundBridgeInstaller;
import de.jakomi1.world.WorldPerformance;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class ProjectServer {
    private final ProjectPlugin plugin;
    private final Scheduler scheduler;
    private final ServerPing serverPing;
    private Component title = Component.empty();
    private Component prefix = Component.empty();
    private final GlobalSettingsTable globalSettings;
    private final StateManager stateManager;
    private final RoleManager roleManager;
    private final NametagManager nametagManager;
    private final TabManager tabManager;
    private final RegionProtection regionProtection;
    private final WorldPerformance worldPerformance;
    private final InvseeManager invseeManager;
    private final EcseeManager ecseeManager;
    private final SkinTable skinTable;
    private final SkinManager skinManager;
    private final CombatManager combatManager;
    private final SidebarManager sidebarManager;
    private final BossBarManager bossBarManager;
    private final BiomeManager biomeManager;
    private final DimensionManager dimensionManager;
    private final WhitelistManager whitelistManager;
    private final ScoreboardManager scoreboardManager;
    private final TeamManager teamManager;
    private final PlaytimeManager playtimeManager;
    private final LinkManager linkManager;
    private final ServerDialogManager dialogManager;
    private final PearlFixManager pearlFixManager;
    private final NicknameManager nicknameManager;
    private final TermsManager termsManager;
    private final ChatManager chatManager;
    private final CommandLogManager commandLogManager;
    private final RespawnManager respawnManager;
    private final ReportManager reportManager;
    private final WorldCycleManager worldCycleManager;
    private final AdvancementManager advancementManager;
    private final JoinManager joinManager;
    private final SilentManager silentManager;
    private final InteractManager interactManager;
    private final BetterBanManager betterBanManager;
    private final MapBrowserManager mapBrowserManager;
    private final ScreenManager screenManager;
    private final ReloadManager reloadManager;

    private SoundBridge soundBridge;
    private SoundBridgeInstaller soundBridgeInstaller;

    private final List<Manager> autoManagers;

    public ProjectServer(ProjectPlugin plugin) {
        this.plugin = plugin;
        this.scheduler = new Scheduler(plugin);

        this.serverPing = new ServerPing(plugin);

        this.globalSettings = new GlobalSettingsTable();
        this.globalSettings.register(plugin);

        this.dialogManager = new ServerDialogManager(this);
        this.stateManager = new StateManager(this, globalSettings);
        this.roleManager = new RoleManager(this);

        this.nametagManager = new NametagManager(this);
        this.tabManager = new TabManager(this);

        this.regionProtection = new RegionProtection(this);
        this.worldPerformance = new WorldPerformance(this);
        this.invseeManager = new InvseeManager(this);
        this.ecseeManager = new EcseeManager(this);

        this.skinTable = new SkinTable();
        this.skinTable.register(plugin);
        this.skinManager = new SkinManager(this, skinTable);

        this.combatManager = new CombatManager(this);

        this.biomeManager = new BiomeManager(this);
        this.dimensionManager = new DimensionManager(this, globalSettings);

        this.whitelistManager = new WhitelistManager(this);
        this.scoreboardManager = new ScoreboardManager(this);
        this.teamManager = new TeamManager(this);
        this.playtimeManager = new PlaytimeManager(this);
        this.linkManager = new LinkManager(this);
        this.sidebarManager = new SidebarManager(this);
        this.bossBarManager = new BossBarManager(this);
        this.pearlFixManager = new PearlFixManager(this);
        this.nicknameManager = new NicknameManager(this);
        this.termsManager = new TermsManager(this);
        this.chatManager = new ChatManager(this);
        this.commandLogManager = new CommandLogManager(this);
        this.respawnManager = new RespawnManager(this);
        this.reportManager = new ReportManager(this);
        this.worldCycleManager = new WorldCycleManager(this);
        this.advancementManager = new AdvancementManager(this);
        this.joinManager = new JoinManager(this);
        this.silentManager = new SilentManager(this);
        this.interactManager = new InteractManager(this);
        this.betterBanManager = new BetterBanManager(this);
        this.mapBrowserManager = new MapBrowserManager(this);
        this.screenManager = new ScreenManager(this);
        this.screenManager.engine(new MapScreenEngine(this, this.screenManager.tileTable()));
        this.reloadManager = new ReloadManager(this);

        this.autoManagers = List.of(
                dialogManager,
                invseeManager,
                ecseeManager,
                whitelistManager,
                scoreboardManager,
                teamManager,
                biomeManager,
                dimensionManager,
                playtimeManager,
                linkManager,
                sidebarManager,
                bossBarManager,
                pearlFixManager,
                nicknameManager,
                termsManager,
                chatManager,
                commandLogManager,
                respawnManager,
                reportManager,
                worldCycleManager,
                joinManager,
                interactManager,
                betterBanManager,
                screenManager,
                reloadManager
        );

        this.installSoundBridge();
    }

    public ProjectPlugin plugin() {
        return plugin;
    }

    public Scheduler scheduler() {
        return scheduler;
    }

    public ServerPing serverPing() {
        return serverPing;
    }

    public StateManager stateManager() {
        return stateManager;
    }

    public RoleManager permissions() {
        return roleManager;
    }

    public NametagManager nametags() {
        return nametagManager;
    }

    public TabManager tab() {
        return tabManager;
    }

    public RegionProtection regionProtection() {
        return regionProtection;
    }

    public WorldPerformance worldPerformance() {
        return worldPerformance;
    }

    public InvseeManager invsee() {
        return invseeManager;
    }

    public EcseeManager ecsee() {
        return ecseeManager;
    }

    public SkinManager skins() {
        return skinManager;
    }

    public CombatManager combat() {
        return combatManager;
    }

    public BiomeManager biomes() {
        return biomeManager;
    }

    public GlobalSettingsTable globalSettings() {
        return globalSettings;
    }

    public DimensionManager dimensions() {
        return dimensionManager;
    }

    public WhitelistManager whitelist() {
        return whitelistManager;
    }

    public ScoreboardManager scoreboards() {
        return scoreboardManager;
    }

    public TeamManager teams() {
        return teamManager;
    }

    public PlaytimeManager playtime() {
        return playtimeManager;
    }

    public LinkManager links() {
        return linkManager;
    }

    public ServerDialogManager dialogs() {
        return dialogManager;
    }

    public PearlFixManager pearls() {
        return pearlFixManager;
    }

    public NicknameManager nicknames() {
        return nicknameManager;
    }

    public TermsManager terms() {
        return termsManager;
    }

    public ChatManager chat() {
        return chatManager;
    }

    public CommandLogManager commandLog() {
        return commandLogManager;
    }

    public RespawnManager respawn() {
        return respawnManager;
    }

    public ReportManager reports() {
        return reportManager;
    }

    public WorldCycleManager worldCycles() {
        return worldCycleManager;
    }

    public AdvancementManager advancements() {
        return advancementManager;
    }

    public JoinManager join() {
        return joinManager;
    }

    public SilentManager silent() {
        return silentManager;
    }

    public InteractManager interact() {
        return interactManager;
    }

    public BetterBanManager betterBan() {
        return betterBanManager;
    }

    public BetterBanManager bans() {
        return betterBanManager;
    }

    public MapBrowserManager mapBrowser() {
        return mapBrowserManager;
    }

    public MapBrowserManager mapBrowsers() {
        return mapBrowserManager;
    }

    public ScreenManager screens() {
        return screenManager;
    }

    public ScreenManager screenManager() {
        return screenManager;
    }

    public ReloadManager reload() {
        return reloadManager;
    }

    /**
     * @return the sound bridge, or {@code null} if Simple Voice Chat is unavailable
     */
    public SoundBridge soundBridge() {
        return soundBridge;
    }

    /**
     * Tries to install the Simple Voice Chat bridge. Safe to call multiple times and
     * safe when Simple Voice Chat is not installed.
     */
    public void installSoundBridge() {
        if (soundBridge != null) {
            return;
        }

        if (soundBridgeInstaller != null) {
            applySoundBridge(soundBridgeInstaller.bridge());
            return;
        }

        if (Bukkit.getPluginManager().getPlugin("voicechat") == null) {
            return;
        }

        try {
            SoundBridgeInstaller installer = SimpleVoiceChatSupport.install(this::applySoundBridge);
            if (installer != null) {
                soundBridgeInstaller = installer;
                applySoundBridge(installer.bridge());
            }
        } catch (Throwable throwable) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Simple Voice Chat bridge could not be installed: "
                            + throwable.getClass().getName() + ": " + throwable.getMessage(),
                    throwable);
        }
    }

    private void applySoundBridge(SoundBridge bridge) {
        if (bridge == null || this.soundBridge == bridge) {
            return;
        }

        this.soundBridge = bridge;
        screenManager.soundBridge(bridge);
        mapBrowserManager.soundBridge(bridge);
    }

    public ProjectServer prefix(Component prefix) {
        this.prefix = prefix;
        plugin.setPrefix(prefix);
        return this;
    }

    public ProjectServer title(Component title) {
        this.title = title;
        plugin.setTitle(title);
        stateManager.refresh();
        return this;
    }

    public Component title() {
        return title;
    }

    public SidebarManager sidebars() {
        return sidebarManager;
    }

    public BossBarManager bossBars() {
        return bossBarManager;
    }

    public void broadcast(Component message) {
        if (message == null) return;
        Bukkit.broadcast(message);
    }

    public @Nullable World world(String name) {
        return name == null ? null : Bukkit.getWorld(name);
    }

    public CommandSender console() {
        return Bukkit.getConsoleSender();
    }

    public void registerEverything() {
        plugin.getRegistry().getRegisterable().forEach(registerable -> registerable.register(plugin));

        stateManager.registerCommand();

        // Install audio bridge before screens start so enabled screens can publish
        // audio immediately. Voice chat may load late, so we also retry below.
        installSoundBridge();

        for (Manager manager : autoManagers) {
            if (manager.defaultState()) {
                manager.enable();
            }
        }

        // Voice chat is usually enabled after this plugin, so retry a few times.
        // installSoundBridge() is idempotent and also safe when voice chat loads late.
        installSoundBridge();
        if (soundBridge == null) {
            scheduler.runLater(this::installSoundBridge, 40L);
            scheduler.runLater(this::installSoundBridge, 100L);
            scheduler.runLater(this::installSoundBridge, 200L);
        }
    }

    public void disable() {
        for (Manager manager : List.of(
                nametagManager,
                tabManager,
                worldPerformance,
                regionProtection,
                invseeManager,
                ecseeManager,
                roleManager,
                dialogManager,
                combatManager,
                biomeManager,
                dimensionManager,
                whitelistManager,
                scoreboardManager,
                teamManager,
                playtimeManager,
                linkManager,
                sidebarManager,
                bossBarManager,
                pearlFixManager,
                nicknameManager,
                termsManager,
                chatManager,
                commandLogManager,
                respawnManager,
                reportManager,
                worldCycleManager,
                advancementManager,
                joinManager,
                silentManager,
                interactManager,
                betterBanManager,
                mapBrowserManager,
                screenManager,
                reloadManager
        )) {
            if (manager.isEnabled()) {
                manager.disable();
            }
        }

        SoundBridgeInstaller installer = soundBridgeInstaller;
        if (installer != null) {
            try {
                installer.close();
            } catch (Throwable ignored) {
                // ignore shutdown races
            }
        }
        soundBridgeInstaller = null;
        soundBridge = null;
    }
}
