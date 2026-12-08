package de.jakomi1.project.screen;

import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.bukkit.block.BlockFace;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager which integrates screen playback (maps) into the ProjectPlugin manager system.
 * <p>
 * The manager owns all managed screens, their media sources, the playback controller
 * and the debug/runtime information of the screens.
 */
public final class LuigiScreenManager implements Manager, ScreenMessages {

    private final ProjectServer server;
    private ScreenEngine engine;
    private final Map<String, ManagedScreen> screens = new ConcurrentHashMap<>();
    private final Map<String, MediaSource> sources = new ConcurrentHashMap<>();
    Map<String, Playlist> playlists = new LinkedHashMap<>();
    Map<String, EventDefinition> events = new LinkedHashMap<>();
    private final PlaybackController playback;
    private final Map<String, VoteSession> votes = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> debugToggles = new ConcurrentHashMap<>();

    private boolean enabled;
    private boolean registerCommand = true;
    private String commandName = "luigiscreen";
    private String permission;

    private int maxScreenWidth = 10;
    private int maxScreenHeight = 6;
    private int maxTotalMaps = 60;
    private double defaultFps = 8;
    private double defaultDistance = 64;
    private boolean defaultAutoStart = true;
    private boolean defaultPermissionRequired = false;
    private double defaultPlaybackTickSeconds = 1;

    public LuigiScreenManager(ProjectServer server) {
        this.server = server;
        this.engine = null;
        this.playback = new PlaybackController(this);
    }

    @Override
    public LuigiScreenManager enable() {
        if (enabled) {
            return this;
        }

        enabled = true;

        if (registerCommand) {
            new LuigiScreenCommand(this).register(server.plugin());
        }

        playback.start();

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        playback.stop();
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public boolean defaultState() {
        return true;
    }

    public ProjectServer server() {
        return server;
    }

    public ScreenEngine engine() {
        return engine;
    }

    public LuigiScreenManager engine(ScreenEngine engine) {
        this.engine = engine;
        return this;
    }

    public LuigiScreenManager commandName(String commandName) {
        this.commandName = commandName == null || commandName.isBlank() ? "luigiscreen" : commandName;
        return this;
    }

    public String commandName() {
        return commandName;
    }

    public LuigiScreenManager registerCommand(boolean register) {
        this.registerCommand = register;
        return this;
    }

    public boolean registerCommand() {
        return registerCommand;
    }

    public LuigiScreenManager permission(String permission) {
        this.permission = permission == null || permission.isBlank() ? null : permission;
        return this;
    }

    public String permission() {
        return permission;
    }

    public Map<String, Playlist> playlists() {
        return playlists;
    }

    public Map<String, EventDefinition> events() {
        return events;
    }

    public org.bukkit.configuration.file.FileConfiguration config() {
        return server.plugin().getConfig();
    }

    public double defaultPlaybackTickSeconds() {
        return defaultPlaybackTickSeconds;
    }

    public ScreenMessages messages() {
        return this;
    }

    public int applyPlaybackGroup(String group, String message, String action) {
        // integration point for studio driven playback groups
        return 0;
    }

    public String plain(String key, Object... placeholders) {
        String result = key == null ? "" : key;
        for (int index = 0; index + 1 < placeholders.length; index += 2) {
            Object value = placeholders[index + 1];
            result = result.replace("{" + placeholders[index] + "}", value == null ? "" : String.valueOf(value));
        }
        return result;
    }

    public Component component(String key, Object... placeholders) {
        String text = plain(key, placeholders);
        return Component.text(text, NamedTextColor.AQUA);
    }

    public int maxScreenWidth() {
        return maxScreenWidth;
    }

    public int maxScreenHeight() {
        return maxScreenHeight;
    }

    public int maxTotalMaps() {
        return maxTotalMaps;
    }

    public double defaultFps() {
        return defaultFps;
    }

    public double defaultDistance() {
        return defaultDistance;
    }

    public boolean defaultAutoStart() {
        return defaultAutoStart;
    }

    public boolean defaultPermissionRequired() {
        return defaultPermissionRequired;
    }

    public LuigiScreenManager maxScreenWidth(int maxScreenWidth) {
        this.maxScreenWidth = maxScreenWidth;
        return this;
    }

    public LuigiScreenManager maxScreenHeight(int maxScreenHeight) {
        this.maxScreenHeight = maxScreenHeight;
        return this;
    }

    public LuigiScreenManager maxTotalMaps(int maxTotalMaps) {
        this.maxTotalMaps = maxTotalMaps;
        return this;
    }

    public LuigiScreenManager defaultFps(double defaultFps) {
        this.defaultFps = defaultFps;
        return this;
    }

    public LuigiScreenManager defaultDistance(double defaultDistance) {
        this.defaultDistance = defaultDistance;
        return this;
    }

    public LuigiScreenManager defaultAutoStart(boolean defaultAutoStart) {
        this.defaultAutoStart = defaultAutoStart;
        return this;
    }

    public LuigiScreenManager defaultPermissionRequired(boolean defaultPermissionRequired) {
        this.defaultPermissionRequired = defaultPermissionRequired;
        return this;
    }

    public LuigiScreenManager defaultPlaybackTickSeconds(double defaultPlaybackTickSeconds) {
        this.defaultPlaybackTickSeconds = defaultPlaybackTickSeconds;
        return this;
    }

    public boolean canUse(CommandSender sender, String subcommand) {
        String permission = permission();
        if (permission == null || permission.isBlank()) {
            return true;
        }
        return sender.hasPermission(permission + ".command." + subcommand.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------
    // screens
    // ------------------------------------------------------------------

    public boolean hasScreen(String id) {
        return screens.containsKey(ScreenDefinition.normalizeId(id));
    }

    public ScreenDefinition screenDefinition(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen == null ? null : screen.definition();
    }

    public List<String> screenIds() {
        List<String> ids = new ArrayList<>(screens.keySet());
        ids.sort(String::compareTo);
        return ids;
    }

    public int screenCount() {
        return screens.size();
    }

    public Component status() {
        if (screens.isEmpty()) {
            return Component.text("No screens configured.", NamedTextColor.YELLOW);
        }
        long enabled = screens.values().stream().filter(ManagedScreen::enabled).count();
        long maps = screens.values().stream().mapToLong(screen -> (long) screen.width() * screen.height()).sum();
        return Component.text("Screens: ", NamedTextColor.GOLD)
                .append(Component.text(String.valueOf(screens.size()), NamedTextColor.WHITE))
                .append(Component.text(" | Enabled: ", NamedTextColor.GOLD))
                .append(Component.text(String.valueOf(enabled), NamedTextColor.WHITE))
                .append(Component.text(" | Maps: ", NamedTextColor.GOLD))
                .append(Component.text(String.valueOf(maps), NamedTextColor.WHITE));
    }

    public Component status(String id) {
        ScreenDefinition definition = screenDefinition(id);
        if (definition == null) {
            return Component.text("Screen not found: " + id, NamedTextColor.RED);
        }
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        ScreenSource source = screen == null ? null : sources.get(sourceKey(screen.definition().source()));
        return Component.text("Screen: ", NamedTextColor.GOLD)
                .append(Component.text(definition.id(), NamedTextColor.WHITE))
                .append(Component.text(" | Enabled: ", NamedTextColor.GOLD))
                .append(Component.text(String.valueOf(definition.enabled()), NamedTextColor.WHITE))
                .append(Component.text(" | Size: ", NamedTextColor.GOLD))
                .append(Component.text(definition.width() + "x" + definition.height(), NamedTextColor.WHITE))
                .append(Component.text(" | FPS: ", NamedTextColor.GOLD))
                .append(Component.text(String.format(Locale.ROOT, "%.1f", definition.fps()), NamedTextColor.WHITE))
                .append(Component.text(" | Source: ", NamedTextColor.GOLD))
                .append(Component.text(source == null ? "none" : source.displayValue(), NamedTextColor.WHITE));
    }

    public boolean createScreen(String id, World world, BlockVector location, int width, int height, BlockFace facing) {
        String normalized = ScreenDefinition.normalizeId(id);
        if (!ScreenDefinition.isValidId(normalized)) {
            return false;
        }
        if (screens.containsKey(normalized)) {
            return false;
        }
        if (!ScreenPolicy.isSizeAllowed(location, ScreenPolicy.secondCorner(location, facing, width, height), facing, maxScreenWidth, maxScreenHeight, maxTotalMaps)) {
            return false;
        }

        ScreenDefinition definition = new ScreenDefinition(
                normalized,
                ScreenSource.rtmp(""),
                defaultFps,
                defaultDistance,
                world.getName(),
                location,
                width,
                height,
                facing,
                defaultAutoStart,
                defaultPermissionRequired,
                ""
        );

        ManagedScreen screen = register(definition, world);

        if (definition.enabled()) {
            sourceFor(definition.source()).start();
        }

        return true;
    }

    public boolean cloneScreen(String sourceId, String cloneId, World world, BlockVector location, BlockFace facing) {
        ManagedScreen original = screens.get(ScreenDefinition.normalizeId(sourceId));
        String normalizedClone = ScreenDefinition.normalizeId(cloneId);
        if (original == null || !ScreenDefinition.isValidId(normalizedClone) || screens.containsKey(normalizedClone)) {
            return false;
        }
        ScreenDefinition source = original.definition();
        ScreenDefinition clone = new ScreenDefinition(
                normalizedClone,
                source.source(),
                source.fps(),
                source.distance(),
                world.getName(),
                location,
                source.width(),
                source.height(),
                facing,
                source.enabled(),
                source.permissionRequired(),
                source.playlist()
        );
        if (!ScreenPolicy.isSizeAllowed(clone.location(), clone.secondCorner(), clone.facing(), maxScreenWidth, maxScreenHeight, maxTotalMaps)) {
            return false;
        }
        ManagedScreen screen = register(clone, world);
        if (clone.enabled()) {
            sourceFor(clone.source()).start();
        }
        return true;
    }

    public boolean removeScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        if (source != null) {
            source.detach(id);
            source.stop();
        }
        screen.destroy();
        screens.remove(ScreenDefinition.normalizeId(id));
        return true;
    }

    public boolean startScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        if (!screen.enabled()) {
            screen.updateDefinition(screen.definition().withEnabled(true));
        }
        sourceFor(screen.definition().source()).start();
        return true;
    }

    public boolean stopScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.updateDefinition(screen.definition().withEnabled(false));
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        if (source != null) {
            source.stop();
        }
        return true;
    }

    public int startAllScreens() {
        int changed = 0;
        for (String id : screenIds()) {
            ManagedScreen screen = screens.get(id);
            if (screen != null && !screen.enabled()) {
                screen.updateDefinition(screen.definition().withEnabled(true));
                changed++;
            }
        }
        for (String id : screenIds()) {
            ManagedScreen screen = screens.get(id);
            if (screen != null && screen.enabled()) {
                sourceFor(screen.definition().source()).start();
            }
        }
        return changed;
    }

    public int stopAllScreens() {
        int changed = 0;
        for (String id : screenIds()) {
            ManagedScreen screen = screens.get(id);
            if (screen != null && screen.enabled()) {
                screen.updateDefinition(screen.definition().withEnabled(false));
                changed++;
            }
        }
        for (Map.Entry<String, MediaSource> entry : sources.entrySet()) {
            if (entry.getValue().isRunning()) {
                entry.getValue().stop();
            }
        }
        return changed;
    }

    public boolean setScreenUrl(String id, String url) {
        return setScreenSource(id, ScreenSource.rtmp(url));
    }

    public boolean setScreenSource(String id, ScreenSource newScreenSource) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || newScreenSource == null || !newScreenSource.isValid()) {
            return false;
        }
        ScreenDefinition oldDefinition = screen.definition();
        if (oldDefinition.source().equals(newScreenSource)
                && oldDefinition.playlist().isBlank()
                && activeSource(id).equals(newScreenSource)) {
            return true;
        }
        screen.updateDefinition(oldDefinition.withSource(newScreenSource).withPlaylist(""));
        return sourceFor(newScreenSource).start();
    }

    public boolean setScreenFps(String id, double fps) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || fps < 0.1 || fps > 20) {
            return false;
        }
        screen.updateDefinition(screen.definition().withFps(fps));
        screen.reloadPerformanceSettings();
        return true;
    }

    public boolean setScreenDistance(String id, double distance) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || distance < 8 || distance > 1024) {
            return false;
        }
        screen.updateDefinition(screen.definition().withDistance(distance));
        return true;
    }

    public boolean setScreenEnabled(String id, boolean enabled) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        if (enabled) {
            return startScreen(id);
        }
        screen.updateDefinition(screen.definition().withEnabled(false));
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        if (source != null) {
            source.stop();
        }
        return true;
    }

    public boolean setScreenPermissionRequired(String id, boolean permissionRequired) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.updateDefinition(screen.definition().withPermissionRequired(permissionRequired));
        return true;
    }

    public boolean setScreenPlaylist(String id, String playlistId) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.updateDefinition(screen.definition().withPlaylist(playlistId));
        return true;
    }

    public boolean clearScreenPlaylist(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.updateDefinition(screen.definition().withPlaylist(""));
        return true;
    }

    public boolean playScreenEvent(String id, String eventId) {
        return playback.playEvent(id, eventId);
    }

    public boolean stopScreenEvent(String id) {
        return playback.stopEvent(id);
    }

    public boolean applyPlaylistSetting(String id, String playlistId) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.updateDefinition(screen.definition().withPlaylist(playlistId));
        return true;
    }

    public boolean switchRuntimeSource(String id, ScreenSource newScreenSource) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || newScreenSource == null || !newScreenSource.isValid()) {
            return false;
        }
        ScreenDefinition oldDefinition = screen.definition();
        screen.updateDefinition(oldDefinition.withSource(newScreenSource));
        return sourceFor(newScreenSource).start();
    }

    public boolean showRuntimeMessage(String id, String message) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        screen.showOfflineFrame(message);
        return true;
    }

    public boolean restoreConfiguredSource(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        return switchRuntimeSource(id, screen.definition().source());
    }

    public ScreenSource activeSource(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen == null ? null : screen.definition().source();
    }

    public boolean screenHasViewerWithPermission(String id, String permission) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen != null && screen.hasViewerWithPermission(permission);
    }

    public boolean allScreenViewersHavePermission(String id, String permission) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen != null && screen.allViewersHavePermission(permission);
    }

    public String explainPlaylistItem(String screen, String playlist, String item) {
        return playback.explainEligibility(screen, playlist, item);
    }

    public int screenViewerCount(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen == null ? 0 : screen.viewers();
    }

    public ScreenHealth screenHealth(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return null;
        }
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        ScreenFrame frame = source == null ? null : source.peekFrame();
        return new ScreenHealth(
                source == null ? "stopped" : source.state(),
                source == null ? "none" : source.lastError(),
                source == null ? -1 : source.lastFrameAgeMillis(),
                source == null ? 0 : source.reconnects(),
                screen.receivedFrames(),
                screen.renderedFrames(),
                0,
                screen.definition().fps(),
                screen.effectiveFps(),
                screen.lastRenderNanos(),
                screen.averageRenderNanos(),
                screen.viewers(),
                0);
    }

    public void resyncScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen != null) {
            screen.prepareViewerResync();
        }
    }

    public PlaybackSnapshot playbackSnapshot(String id) {
        return playback.snapshot(id);
    }

    public List<PlaybackItemView> playlistItems(String playlistId) {
        return playback.playlistItems(playlistId);
    }

    public List<PlaybackItemView> eventItems(String eventId) {
        return playback.eventItems(eventId);
    }

    public Map<String, Integer> simulatePlaylist(String playlistId, int selections) {
        return playback.simulate(playlistId, selections);
    }

    public boolean pausePlayback(String id, boolean paused) {
        return playback.pause(id, paused);
    }

    public boolean togglePlaybackRepeat(String id) {
        return playback.toggleRepeat(id);
    }

    public boolean skipPlayback(String id) {
        return playback.skip(id);
    }

    public boolean queuePlayback(String id, ScreenSource source, String label, long durationMillis, boolean playNow) {
        return playback.queue(id, source, label, durationMillis, playNow);
    }

    public boolean clearPlaybackQueue(String id) {
        return playback.clearQueue(id);
    }

    public boolean removeQueuedPlayback(String id, int index) {
        return playback.removeQueued(id, index);
    }

    public boolean moveQueuedPlayback(String id, int index, int direction) {
        return playback.moveQueued(id, index, direction);
    }

    public boolean playQueuedNow(String id, int index) {
        return playback.playQueuedNow(id, index);
    }

    public boolean returnToAutomation(String id) {
        return playback.returnToAutomation(id);
    }

    public void resetPlayback(String id) {
        playback.resetRuntime(id);
    }

    public void reloadPlaybackDefinitions() {
        playback.reload();
    }

    public boolean reloadScreenConfig() {
        playback.stop();
        stopSources();
        for (ManagedScreen screen : screens.values()) {
            screen.destroy();
        }
        screens.clear();
        sources.clear();
        playlists = new LinkedHashMap<>();
        events = new LinkedHashMap<>();
        playback.reload();
        return true;
    }

    public boolean toggleDebug(Player player) {
        if (player == null) {
            return false;
        }
        boolean enabledDebug = !debugToggles.getOrDefault(player.getUniqueId(), false);
        debugToggles.put(player.getUniqueId(), enabledDebug);
        return enabledDebug;
    }

    public DebugSnapshot debugSnapshot() {
        long received = 0;
        long rendered = 0;
        long replaced = 0;
        long viewers = 0;
        boolean frameQueued = false;
        long lastRender = 0;
        long averageRender = 0;
        long buffers = 0;
        double effectiveFps = 0;
        String renderError = "none";
        int enabledScreens = 0;
        int sourceCount = sources.size();

        for (ManagedScreen screen : screens.values()) {
            received += screen.receivedFrames();
            rendered += screen.renderedFrames();
            replaced += screen.replacedFrames();
            viewers += screen.viewers();
            frameQueued |= screen.frameQueued();
            lastRender = Math.max(lastRender, screen.lastRenderNanos());
            averageRender = Math.max(averageRender, screen.averageRenderNanos());
            buffers += screen.pixelWidth() * screen.pixelHeight() * Integer.BYTES;
            effectiveFps = Math.max(effectiveFps, screen.effectiveFps());
            renderError = screen.lastRenderError();
            if (screen.enabled()) {
                enabledScreens++;
            }
        }

        String streamState = "stopped";
        String streamError = "none";
        long reconnects = 0;
        long lastFrameAge = -1;
        int sourceWidth = 0;
        int sourceHeight = 0;

        for (MediaSource source : sources.values()) {
            streamState = source.state();
            streamError = source.lastError();
            reconnects += source.reconnects();
            lastFrameAge = source.lastFrameAgeMillis();
            if (source.hasFrame()) {
                ScreenFrame frame = source.peekFrame();
                if (frame != null) {
                    sourceWidth = frame.width();
                    sourceHeight = frame.height();
                }
            }
        }

        return new DebugSnapshot(
                streamState,
                streamError,
                sourceWidth,
                sourceHeight,
                reconnects,
                lastFrameAge,
                received,
                rendered,
                replaced,
                frameQueued,
                lastRender,
                averageRender,
                buffers,
                effectiveFps,
                renderError,
                screens.size(),
                enabledScreens,
                sourceCount);
    }

    public BufferedImage screenPreview(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return null;
        }
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        if (source == null || !source.hasFrame()) {
            return null;
        }
        ScreenFrame frame = source.peekFrame();
        if (frame == null) {
            return null;
        }
        BufferedImage image = new BufferedImage(Math.max(1, frame.width()), Math.max(1, frame.height()), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int index = y * frame.width() + x;
                image.setRGB(x, y, frame.pixels()[index]);
            }
        }
        return image;
    }

    public long screenPreviewVersion(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return 0;
        }
        MediaSource source = sources.get(sourceKey(screen.definition().source()));
        return source == null ? 0 : source.lastFrameAgeMillis();
    }

    public boolean startVote(Player player, String screenId, List<String> options, long durationMillis) {
        if (player == null) {
            return false;
        }
        if (!canVote(player)) {
            return false;
        }
        VoteSession session = new VoteSession(
                ScreenDefinition.normalizeId(screenId),
                durationMillis,
                options == null ? List.of() : options,
                System.currentTimeMillis() + durationMillis);
        votes.put(session.screen(), session);
        return true;
    }

    public boolean finishVote(Player player, String screenId) {
        VoteSession session = votes.remove(ScreenDefinition.normalizeId(screenId));
        return session != null;
    }

    public VoteStatus voteStatus(String screenId) {
        VoteSession session = votes.get(ScreenDefinition.normalizeId(screenId));
        if (session == null) {
            return null;
        }
        return new VoteStatus(
                session.screen(),
                Math.max(0, session.endsAtMillis - System.currentTimeMillis()),
                session.results,
                session.voters.size());
    }

    public boolean castVote(Player player, String screenId, String option) {
        VoteSession session = votes.get(ScreenDefinition.normalizeId(screenId));
        if (session == null || player == null) {
            return false;
        }
        if (!session.options.contains(option)) {
            return false;
        }
        session.voters.put(player.getUniqueId(), option);
        session.results.put(option, session.results.getOrDefault(option, 0) + 1);
        return true;
    }

    private boolean canVote(Player player) {
        if (player == null) {
            return false;
        }
        return player.hasPermission(ScreenPermissions.ADMIN)
                || player.hasPermission("luigiscreen.menu.live");
    }

    public boolean mediaFolderSources(String folder, List<SourceType> allowedTypes) {
        return true;
    }

    public boolean beginMediaMtxSetup(Player player, String situation) {
        return situation != null && !situation.isBlank();
    }

    public boolean applyGeneratedStreamUrl(String streamUrl) {
        if (streamUrl == null || streamUrl.isBlank()) {
            return false;
        }
        for (ManagedScreen screen : screens.values()) {
            ScreenSource source = screen.definition().source();
            if (source == null || source.key() == null) {
                continue;
            }
            if (!ScreenSource.rtmp(streamUrl).equals(source)) {
                continue;
            }
            switchRuntimeSource(screen.id(), ScreenSource.rtmp(streamUrl));
        }
        return true;
    }

    public boolean isStreamRestartPending() {
        return false;
    }

    public void openStudio(Player player) {
        // studio dashboard integration point
    }

    private String sourceKey(ScreenSource source) {
        return source == null ? "" : source.key();
    }

    private MediaSource sourceFor(ScreenSource source) {
        String key = sourceKey(source);
        MediaSource mediaSource = sources.computeIfAbsent(key, ignored -> new MediaSource(source));
        return mediaSource;
    }

    private ManagedScreen register(ScreenDefinition definition, World world) {
        ManagedScreen screen = new ManagedScreen(engine, definition, world);
        screens.put(definition.id(), screen);
        MediaSource source = sources.get(sourceKey(definition.source()));
        if (source == null) {
            source = new MediaSource(definition.source());
            sources.put(sourceKey(definition.source()), source);
        }
        source.attach(definition.id());
        if (definition.enabled()) {
            source.start();
        }
        return screen;
    }

    private void stopSources() {
        for (MediaSource source : sources.values()) {
            source.stop();
        }
    }

    private void startPlayback() {
        playback.start();
    }

    private static final class VoteSession {
        private final String screen;
        private final long endsAtMillis;
        private final List<String> options;
        private final java.util.Map<UUID, String> voters = new java.util.HashMap<>();
        private final java.util.Map<String, Integer> results = new java.util.LinkedHashMap<>();

        private VoteSession(String screen, long endsAtMillis, List<String> options, long endMillis) {
            this.screen = screen;
            this.endsAtMillis = endMillis;
            this.options = options == null ? List.of() : options;
        }

        private String screen() {
            return screen;
        }

        private long endsAtMillis() {
            return endsAtMillis;
        }

        private List<String> options() {
            return options;
        }

        private java.util.Map<UUID, String> voters() {
            return voters;
        }

        private java.util.Map<String, Integer> results() {
            return results;
        }
    }
}
