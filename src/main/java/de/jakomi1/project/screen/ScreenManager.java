package de.jakomi1.project.screen;

import de.jakomi1.database.table.ScreenTable;
import de.jakomi1.database.table.ScreenTileTable;
import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.sound.NoopSoundBridge;
import de.jakomi1.project.sound.SoundBridge;
import de.jakomi1.scheduler.Scheduler;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.bukkit.block.BlockFace;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager which integrates screen playback (maps) into the ProjectPlugin manager system.
 * <p>
 * The manager owns all managed screens, their media sources, the playback controller
 * and the debug/runtime information of the screens.
 */
public final class ScreenManager implements Manager, ScreenMessages {

    private final ProjectServer server;
    private ScreenEngine engine;
    private final Map<String, ManagedScreen> screens = new ConcurrentHashMap<>();
    private final Map<String, MediaSource> sources = new ConcurrentHashMap<>();
    Map<String, Playlist> playlists = new LinkedHashMap<>();
    Map<String, EventDefinition> events = new LinkedHashMap<>();
    private final PlaybackController playback;
    private final Map<String, VoteSession> votes = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> debugToggles = new ConcurrentHashMap<>();
    private final ScreenTable screenTable = new ScreenTable();
    private final ScreenTileTable tileTable = new ScreenTileTable();
    private final Map<String, ScreenDefinition> persistedDefinitions = new ConcurrentHashMap<>();

    private SoundBridge soundBridge;
    private MediaDecoderFactory decoderFactory;
    private Scheduler.Task renderTask;
    private boolean tableRegistered;
    private boolean tileTableRegistered;
    private ScreenEntityListener entityListener;

    private boolean enabled;
    private boolean registerCommand = true;
    private String commandName = "screen";
    private String permission;

    private int maxScreenWidth = 10;
    private int maxScreenHeight = 6;
    private int maxTotalMaps = 60;
    private double defaultFps = 8;
    private double defaultDistance = 64;
    private double defaultVolume = 1.0D;
    private boolean debugLogging;
    private boolean defaultAutoStart = true;
    private boolean defaultPermissionRequired = false;
    private double defaultPlaybackTickSeconds = 1;

    public ScreenManager(ProjectServer server) {
        this.server = server;
        this.engine = null;
        this.playback = new PlaybackController(this);
        this.decoderFactory = new FfmpegMediaDecoderFactory(server.plugin().getDataFolder().toPath());
    }

    @Override
    public ScreenManager enable() {
        if (enabled) {
            return this;
        }

        enabled = true;

        if (!tableRegistered) {
            tableRegistered = true;
            screenTable.register(server.plugin());
        }
        if (!tileTableRegistered) {
            tileTableRegistered = true;
            tileTable.register(server.plugin());
        }

        loadPersistedScreens();

        if (entityListener == null) {
            entityListener = new ScreenEntityListener(this);
            entityListener.register(server.plugin());
        }

        if (registerCommand) {
            new ScreenCommand(this).register(server.plugin());
        }

        playback.loadDefinitions();
        playback.start();

        renderTask = server.scheduler().runTimer(this::tickScreens, 1L, 1L);
        server.scheduler().runLater(this::cleanupLoadedChunks, 40L);
        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        if (renderTask != null) {
            renderTask.cancel();
            renderTask = null;
        }

        playback.stop();
        stopSources();

        for (String id : new ArrayList<>(screens.keySet())) {
            activeSoundBridge().stopScreenAudio(screenAudioId(id));
        }

        for (ManagedScreen screen : screens.values()) {
            screen.destroy();
        }
        screens.clear();
        sources.clear();
        persistedDefinitions.clear();

        if (entityListener != null) {
            entityListener.unregister();
            entityListener = null;
        }

        JavaFxWebRuntime.shutdown();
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

    /**
     * Binds the audio bridge used for screen and browser audio.
     */
    public ScreenManager soundBridge(SoundBridge soundBridge) {
        this.soundBridge = soundBridge;
        return this;
    }

    public SoundBridge soundBridge() {
        return soundBridge;
    }

    /**
     * Replaces the factory which turns media sources into decoders.
     */
    public ScreenManager decoderFactory(MediaDecoderFactory decoderFactory) {
        this.decoderFactory = decoderFactory;
        return this;
    }

    public MediaDecoderFactory decoderFactory() {
        return decoderFactory;
    }

    private MediaSource createSource(ScreenSource source) {
        MediaSource mediaSource = new MediaSource(source, decoderFactory);
        mediaSource.audioSink(pcm -> broadcastAudio(mediaSource, pcm));
        return mediaSource;
    }

    private void broadcastAudio(MediaSource source, short[] pcmAudio) {
        if (source == null || pcmAudio == null) {
            return;
        }
        for (String screenId : source.screens()) {
            sendScreenAudio(screenId, pcmAudio);
        }
    }

    private SoundBridge activeSoundBridge() {
        SoundBridge current = soundBridge;
        if (current != null) {
            return current;
        }
        SoundBridge fromServer = server.soundBridge();
        return fromServer == null ? NoopSoundBridge.INSTANCE : fromServer;
    }

    /**
     * Feeds a PCM frame into the spatial audio stream of a screen.
     *
     * @param id       screen id
     * @param pcmAudio mono 48kHz 16 bit frame, or {@code null} to keep the stream alive
     * @return {@code true} if the frame was accepted
     */
    private volatile long lastNoBridgeWarn;

    public boolean sendScreenAudio(String id, short[] pcmAudio) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }

        World world = resolveWorld(screen);
        ScreenDefinition definition = screen.definition();
        BlockVector location = definition.location();
        if (world == null || location == null) {
            return false;
        }

        SoundBridge bridge = activeSoundBridge();
        if (bridge == NoopSoundBridge.INSTANCE) {
            long now = System.currentTimeMillis();
            if (now - lastNoBridgeWarn > 5000L) {
                lastNoBridgeWarn = now;
                server.plugin().getLogger().warning("[ScreenAudio] No voice chat bridge available - screen audio cannot play.");
            }
            return false;
        }

        double[] center = screenAudioCenter(definition);
        return bridge.playScreenAudio(
                screenAudioId(screen.id()),
                world,
                center[0], center[1], center[2],
                definition.distance(),
                applyVolume(pcmAudio, definition.volume()));
    }

    private static double[] screenAudioCenter(ScreenDefinition definition) {
        BlockVector topLeft = definition.location();
        double x = topLeft.getBlockX() + 0.5D;
        double y = topLeft.getBlockY() + 0.5D - ((definition.height() - 1) / 2.0D);
        double z = topLeft.getBlockZ() + 0.5D;

        BlockFace facing = definition.facing() == null ? BlockFace.NORTH : definition.facing();
        double colCenter = (definition.width() - 1) / 2.0D;
        switch (facing) {
            case EAST -> z = topLeft.getBlockZ() + 0.5D - colCenter;
            case WEST -> z = topLeft.getBlockZ() + 0.5D + colCenter;
            case NORTH -> x = topLeft.getBlockX() + 0.5D - colCenter;
            case SOUTH -> x = topLeft.getBlockX() + 0.5D + colCenter;
            default -> {
                // Unknown facing: keep top-left block center as safe fallback.
            }
        }

        return new double[] {x, y, z};
    }

    private static short[] applyVolume(short[] pcmAudio, double volume) {
        if (pcmAudio == null || volume == 1.0D) {
            return pcmAudio;
        }
        short[] scaled = new short[pcmAudio.length];
        for (int i = 0; i < pcmAudio.length; i++) {
            int sample = (int) Math.round(pcmAudio[i] * volume);
            if (sample > Short.MAX_VALUE) {
                sample = Short.MAX_VALUE;
            } else if (sample < Short.MIN_VALUE) {
                sample = Short.MIN_VALUE;
            }
            scaled[i] = (short) sample;
        }
        return scaled;
    }

    /**
     * Stops the spatial audio stream of a screen.
     */
    public boolean stopScreenAudio(String id) {
        return activeSoundBridge().stopScreenAudio(screenAudioId(ScreenDefinition.normalizeId(id)));
    }

    private static UUID screenAudioId(String screenId) {
        return UUID.nameUUIDFromBytes(("project-screen:" + screenId).getBytes(StandardCharsets.UTF_8));
    }

    private World resolveWorld(ManagedScreen screen) {
        World world = screen.world();
        if (world != null) {
            return world;
        }
        return server.world(screen.definition().world());
    }

    public ScreenEngine engine() {
        return engine;
    }

    /**
     * Shared map-id table used by the map engine to reuse map views across
     * restarts and reloads instead of permanently creating new maps.
     */
    public ScreenTileTable tileTable() {
        return tileTable;
    }

    /**
     * Removes stale screen entities in a chunk. Called by the chunk load
     * listener and by the startup scan.
     */
    public void cleanupChunk(Chunk chunk) {
        ScreenEngine currentEngine = engine;
        if (currentEngine == null || chunk == null) {
            return;
        }
        try {
            currentEngine.cleanupChunk(chunk);
        } catch (Throwable ignored) {
            // Cleanup is best effort and must never break chunk loading.
        }
    }

    private void cleanupLoadedChunks() {
        if (!enabled) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            Chunk[] loaded;
            try {
                loaded = world.getLoadedChunks();
            } catch (Throwable ignored) {
                continue;
            }
            for (Chunk chunk : loaded) {
                Location location = new Location(world,
                        (chunk.getX() << 4) + 8.0D,
                        world.getMinHeight(),
                        (chunk.getZ() << 4) + 8.0D);
                server.scheduler().runRegion(location, () -> cleanupChunk(chunk));
            }
        }
    }

    public ScreenManager engine(ScreenEngine engine) {
        this.engine = engine;
        for (ManagedScreen screen : screens.values()) {
            screen.engine(engine);
        }
        return this;
    }

    public ScreenManager commandName(String commandName) {
        this.commandName = commandName == null || commandName.isBlank() ? "screen" : commandName;
        return this;
    }

    public String commandName() {
        return commandName;
    }

    public ScreenManager registerCommand(boolean register) {
        this.registerCommand = register;
        return this;
    }

    public boolean registerCommand() {
        return registerCommand;
    }

    public ScreenManager permission(String permission) {
        this.permission = permission == null || permission.isBlank() ? null : permission;
        return this;
    }

    public String permission() {
        return permission == null ? "" : permission;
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

    public ScreenManager maxScreenWidth(int maxScreenWidth) {
        this.maxScreenWidth = maxScreenWidth;
        return this;
    }

    public ScreenManager maxScreenHeight(int maxScreenHeight) {
        this.maxScreenHeight = maxScreenHeight;
        return this;
    }

    public ScreenManager maxTotalMaps(int maxTotalMaps) {
        this.maxTotalMaps = maxTotalMaps;
        return this;
    }

    public ScreenManager defaultFps(double defaultFps) {
        this.defaultFps = defaultFps;
        return this;
    }

    public ScreenManager defaultDistance(double defaultDistance) {
        this.defaultDistance = defaultDistance;
        return this;
    }

    public ScreenManager defaultAutoStart(boolean defaultAutoStart) {
        this.defaultAutoStart = defaultAutoStart;
        return this;
    }

    public ScreenManager defaultPermissionRequired(boolean defaultPermissionRequired) {
        this.defaultPermissionRequired = defaultPermissionRequired;
        return this;
    }

    public ScreenManager defaultPlaybackTickSeconds(double defaultPlaybackTickSeconds) {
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
        MediaSource source = screen == null ? null : sources.get(sourceKey(screen.id(), screen.definition().source()));
        return Component.text("Screen: ", NamedTextColor.GOLD)
                .append(Component.text(definition.id(), NamedTextColor.WHITE))
                .append(Component.text(" | Enabled: ", NamedTextColor.GOLD))
                .append(Component.text(String.valueOf(definition.enabled()), NamedTextColor.WHITE))
                .append(Component.text(" | Size: ", NamedTextColor.GOLD))
                .append(Component.text(definition.width() + "x" + definition.height(), NamedTextColor.WHITE))
                .append(Component.text(" | FPS: ", NamedTextColor.GOLD))
                .append(Component.text(String.format(Locale.ROOT, "%.1f", definition.fps()), NamedTextColor.WHITE))
                .append(Component.text(" | Volume: ", NamedTextColor.GOLD))
                .append(Component.text(String.format(Locale.ROOT, "%.2f", definition.volume()), NamedTextColor.WHITE))
                .append(Component.text(" | Source: ", NamedTextColor.GOLD))
                .append(Component.text(source == null ? "none" : source.source().displayValue(), NamedTextColor.WHITE));
    }

    public boolean createScreen(String id, World world, BlockVector location, int width, int height, BlockFace facing) {
        return createScreen(id, ScreenSource.rtmp(""), world, location, width, height, facing);
    }

    /**
     * Creates a screen which is immediately bound to the given media source.
     */
    public boolean createScreen(String id, ScreenSource source, World world, BlockVector location,
                                int width, int height, BlockFace facing) {
        String normalized = ScreenDefinition.normalizeId(id);
        if (world == null || location == null || facing == null) {
            return false;
        }
        if (!ScreenDefinition.isValidId(normalized)) {
            return false;
        }
        if (screens.containsKey(normalized)) {
            return false;
        }
        if (!ScreenPolicy.isSizeAllowed(location, ScreenPolicy.secondCorner(location, facing, width, height), facing, maxScreenWidth, maxScreenHeight, maxTotalMaps)) {
            return false;
        }

        ScreenSource effectiveSource = source == null ? ScreenSource.rtmp("") : source;
        ScreenDefinition definition = new ScreenDefinition(
                normalized,
                effectiveSource,
                defaultFps,
                defaultDistance,
                world.getName(),
                location,
                width,
                height,
                facing,
                defaultAutoStart,
                defaultPermissionRequired,
                "",
                defaultVolume
        );

        ManagedScreen screen = register(definition, world);

        if (definition.enabled()) {
            MediaSource mediaSource = sourceFor(normalized, effectiveSource);
            mediaSource.attach(normalized);
            mediaSource.start();
        }

        return true;
    }

    public boolean cloneScreen(String sourceId, String cloneId, World world, BlockVector location, BlockFace facing) {
        ManagedScreen original = screens.get(ScreenDefinition.normalizeId(sourceId));
        String normalizedClone = ScreenDefinition.normalizeId(cloneId);
        if (world == null || location == null || facing == null) {
            return false;
        }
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
                source.playlist(),
                source.volume()
        );
        if (!ScreenPolicy.isSizeAllowed(clone.location(), clone.secondCorner(), clone.facing(), maxScreenWidth, maxScreenHeight, maxTotalMaps)) {
            return false;
        }
        ManagedScreen screen = register(clone, world);
        if (clone.enabled()) {
            sourceFor(clone.id(), clone.source()).start();
        }
        return true;
    }

    public boolean removeScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
        if (source != null) {
            source.detach(id);
            if (source.screens().isEmpty()) {
                source.stop();
                sources.remove(sourceKey(screen.id(), screen.definition().source()), source);
            }
        }
        screen.destroy();
        screens.remove(ScreenDefinition.normalizeId(id));
        persistedDefinitions.remove(screen.definition().id());
        if (tableRegistered) {
            screenTable.remove(screen.definition().id());
            screenTable.flushAsync();
        }
        activeSoundBridge().stopScreenAudio(screenAudioId(screen.definition().id()));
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
        MediaSource source = sourceFor(screen.id(), screen.definition().source());
        source.attach(screen.id());
        // Explicit start should always produce a fresh decoder so a stale/dead
        // ffmpeg or audio pipeline cannot survive a manual restart.
        if (source.isRunning() || "error".equals(source.state())) {
            source.stop();
        }
        source.start();
        return true;
    }

    public boolean stopScreen(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        stopScreenInternal(screen);
        return true;
    }

    /**
     * Stops a screen and removes everything it rendered. The definition is kept
     * (disabled) so the same screen can be started again later.
     */
    private void stopScreenInternal(ManagedScreen screen) {
        if (screen == null) {
            return;
        }
        screen.updateDefinition(screen.definition().withEnabled(false));
        releaseSource(screen);
        activeSoundBridge().stopScreenAudio(screenAudioId(screen.id()));
        clearDisplaySoon(screen);
    }

    private void clearDisplaySoon(ManagedScreen screen) {
        World world = resolveWorld(screen);
        BlockVector location = screen.definition().location();
        if (world == null || location == null) {
            screen.clearDisplay();
            return;
        }
        Location target = new Location(world,
                location.getBlockX(), location.getBlockY(), location.getBlockZ());
        server.scheduler().runRegion(target, () -> {
            try {
                screen.clearDisplay();
            } catch (Throwable ignored) {
                // Cleanup is best effort; the chunk load scan is the safety net.
            }
        });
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
                MediaSource source = sourceFor(screen.id(), screen.definition().source());
                source.attach(screen.id());
                source.start();
            }
        }
        return changed;
    }

    public int stopAllScreens() {
        int changed = 0;
        for (String id : screenIds()) {
            ManagedScreen screen = screens.get(id);
            if (screen != null && screen.enabled()) {
                changed++;
            }
        }
        for (ManagedScreen screen : screens.values()) {
            stopScreenInternal(screen);
        }
        return changed;
    }

    public boolean setScreenUrl(String id, String url) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return false;
        }
        ScreenSource next = screen.definition().source().type() == SourceType.WEB
                ? ScreenSource.web(url)
                : ScreenSource.rtmp(url);
        return setScreenSource(id, next);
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
        rebindSource(screen.id(), oldDefinition.source(), newScreenSource);
        return true;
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

    /**
     * Sets the playback volume of a single screen. {@code 1.0} keeps the source
     * volume, values below {@code 1.0} make the audio quieter.
     */
    public boolean setScreenVolume(String id, double volume) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || !Double.isFinite(volume) || volume < 0.0D || volume > 2.0D) {
            return false;
        }
        screen.updateDefinition(screen.definition().withVolume(volume));
        return true;
    }

    /**
     * Default volume applied to newly created screens. Existing screens keep
     * their own value until {@link #setScreenVolume(String, double)} changes it.
     */
    public ScreenManager defaultVolume(double volume) {
        if (Double.isFinite(volume)) {
            this.defaultVolume = Math.max(0.0D, Math.min(2.0D, volume));
        }
        return this;
    }

    public double defaultVolume() {
        return defaultVolume;
    }

    /**
     * Enables or disables the verbose {@code [Screen]} debug output on the console.
     * Errors and warnings are always printed, only the periodic status lines are
     * affected. Disabled by default.
     */
    public ScreenManager debugLogging(boolean value) {
        this.debugLogging = value;
        ScreenDebug.enabled(value);
        return this;
    }

    public boolean debugLogging() {
        return debugLogging;
    }

    /**
     * Moves or resizes an existing screen. Moving to another world is not
     * supported, because the renderer keeps a bound world reference.
     */
    public boolean updateScreenGeometry(String id, World world, BlockVector location,
                                        int width, int height, BlockFace facing) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || world == null || location == null || facing == null) {
            return false;
        }
        World boundWorld = screen.world();
        if (boundWorld != null && !boundWorld.getName().equals(world.getName())) {
            return false;
        }
        if (!ScreenPolicy.isSizeAllowed(location, ScreenPolicy.secondCorner(location, facing, width, height),
                facing, maxScreenWidth, maxScreenHeight, maxTotalMaps)) {
            return false;
        }
        screen.updateDefinition(screen.definition().withGeometry(world.getName(), location, width, height, facing));
        applyWebTarget(screen);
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
        releaseSource(screen);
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
        rebindSource(screen.id(), oldDefinition.source(), newScreenSource);
        return true;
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

    public String sourceDebug(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return "screen-missing";
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
        if (source == null) {
            return "source-missing key=" + sourceKey(screen.id(), screen.definition().source());
        }
        return "state=" + source.state()
                + " err=" + source.lastError()
                + " age=" + source.lastFrameAgeMillis() + "ms"
                + " attached=" + source.isAttached(screen.id())
                + " running=" + source.isRunning()
                + " viewers=" + screen.viewers();
    }

    public String explainPlaylistItem(String screen, String playlist, String item) {
        return playback.explainEligibility(screen, playlist, item);
    }

    public int screenViewerCount(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen == null ? 0 : screen.viewers();
    }

    public Set<UUID> screenViewerIds(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        return screen == null ? Set.of() : screen.viewerIds();
    }

    // ------------------------------------------------------------------
    // web browser interaction
    // ------------------------------------------------------------------

    /**
     * @return the browser decoder of a web screen, or {@code null} for other
     * screens and while the browser is not running
     */
    public WebMediaDecoder webDecoder(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || screen.definition().source().type() != SourceType.WEB) {
            return null;
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
        if (source == null) {
            return null;
        }
        MediaDecoder decoder = source.decoder();
        return decoder instanceof WebMediaDecoder web ? web : null;
    }

    public boolean webInput(String id, String text) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.sendText(text);
    }

    public boolean webKey(String id, String keyName, String action) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.handleKey(keyName, action);
    }

    public boolean webScript(String id, String script) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.executeJavaScript(script);
    }

    public boolean webClick(String id, double xRatio, double yRatio, String button) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.click(xRatio, yRatio, button);
    }

    public boolean webReload(String id) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.reload();
    }

    public boolean webLoadUrl(String id, String url) {
        WebMediaDecoder decoder = webDecoder(id);
        return decoder != null && decoder.loadUrl(url);
    }

    /**
     * Changes the render resolution of a running browser, for example when the
     * display is resized or scaled.
     */
    public boolean setWebResolution(String id, int width, int height) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null || screen.definition().source().type() != SourceType.WEB
                || width < 1 || height < 1) {
            return false;
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
        if (source == null) {
            return false;
        }
        source.targetSize(width, height);
        MediaDecoder decoder = source.decoder();
        if (decoder instanceof WebMediaDecoder web) {
            web.resize(width, height);
        }
        return true;
    }

    public ScreenHealth screenHealth(String id) {
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(id));
        if (screen == null) {
            return null;
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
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

    /**
     * Registers or replaces a runtime playlist and makes it visible to the
     * playback controller immediately.
     */
    public void registerPlaylist(Playlist playlist) {
        if (playlist == null || playlist.id() == null || playlist.id().isBlank()) {
            return;
        }
        playlists.put(playlist.id(), playlist);
        playback.reload();
    }

    public boolean setScreenPlaylistRuntime(String id, String playlistId) {
        return playback.setPlaylist(id, playlistId);
    }

    public boolean reloadScreenConfig() {
        playback.stop();
        stopSources();
        for (ManagedScreen screen : screens.values()) {
            activeSoundBridge().stopScreenAudio(screenAudioId(screen.id()));
            screen.destroy();
        }
        screens.clear();
        sources.clear();
        persistedDefinitions.clear();
        playlists = new LinkedHashMap<>();
        events = new LinkedHashMap<>();
        playback.loadDefinitions();
        loadPersistedScreens();
        playback.start();
        server.scheduler().runLater(this::cleanupLoadedChunks, 20L);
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
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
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
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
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
                || player.hasPermission(ScreenPermissions.LIVE);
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

    private void loadPersistedScreens() {
        for (String id : screenTable.keys()) {
            String raw = screenTable.get(id);
            ScreenDefinition definition = ScreenDefinition.decode(raw);
            if (definition == null) {
                continue;
            }

            World world = server.world(definition.world());
            if (world == null) {
                continue;
            }

            if (screens.containsKey(definition.id())) {
                continue;
            }

            register(definition, world);
            persistedDefinitions.put(definition.id(), definition);
        }
    }

    private void tickScreens() {
        if (screens.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();

        // Move frames which the media sources decoded into the managed screens.
        // A source may be shared by several screens, so it is polled only once
        // per tick and the frame is offered to every attached screen.
        for (Map.Entry<String, MediaSource> entry : sources.entrySet()) {
            MediaSource source = entry.getValue();
            if (source == null) {
                continue;
            }
            ScreenFrame frame = source.pollFrame();
            if (frame == null) {
                continue;
            }
            for (ManagedScreen screen : screens.values()) {
                if (source.isAttached(screen.id())) {
                    screen.offerFrame(frame);
                }
            }
        }

        refreshAllViewers();

        for (ManagedScreen screen : screens.values()) {
            BlockVector location = screen.definition().location();
            World world = resolveWorld(screen);

            if (location == null || world == null) {
                persistIfChanged(screen);
                continue;
            }

            if (Scheduler.isFolia()) {
                Location target = new Location(world,
                        location.getBlockX(), location.getBlockY(), location.getBlockZ());
                server.scheduler().runRegion(target, () -> tickScreen(screen, now));
            } else {
                tickScreen(screen, now);
            }
        }
    }

    private void refreshAllViewers() {
        List<ViewerPosition> positions = new ArrayList<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                Location location = player.getLocation();
                World world = location.getWorld();
                positions.add(new ViewerPosition(
                        player.getUniqueId(),
                        world == null ? "" : world.getName(),
                        location.getX(),
                        location.getY(),
                        location.getZ()));
            } catch (Throwable ignored) {
                // A player which is being unloaded cannot be inspected safely.
            }
        }

        for (ManagedScreen screen : screens.values()) {
            screen.refreshViewers(positions);
        }
    }

    private void tickScreen(ManagedScreen screen, long now) {
        screen.flushPendingFrame(now);
        persistIfChanged(screen);
    }

    private void persistIfChanged(ManagedScreen screen) {
        if (screenTable == null) {
            return;
        }

        ScreenDefinition current = screen.definition();
        ScreenDefinition previous = persistedDefinitions.get(current.id());

        if (current.equals(previous)) {
            return;
        }

        screenTable.put(current.id(), current.encode());
        screenTable.flushAsync();
        persistedDefinitions.put(current.id(), current);
    }

    private String sourceKey(ScreenSource source) {
        return source == null ? "" : source.key();
    }

    /**
     * Web browsers keep their own page state and view size, so every browser
     * screen owns a dedicated source instead of sharing one by url. Media
     * sources (streams, videos, images) keep sharing by their source key.
     */
    private String sourceKey(String screenId, ScreenSource source) {
        String base = sourceKey(source);
        if (source == null || source.type() != SourceType.WEB) {
            return base;
        }
        return base + "\u0000" + ScreenDefinition.normalizeId(screenId);
    }

    private MediaSource sourceFor(ScreenSource source) {
        String key = sourceKey(source);
        MediaSource mediaSource = sources.computeIfAbsent(key, ignored -> createSource(source));
        return mediaSource;
    }

    private MediaSource sourceFor(String screenId, ScreenSource source) {
        String key = sourceKey(screenId, source);
        MediaSource mediaSource = sources.computeIfAbsent(key, ignored -> createSource(source));
        configureWebSource(screenId, mediaSource);
        return mediaSource;
    }

    /**
     * Passes the current wall size and viewer demand to a browser source so the
     * WebView only renders while somebody can actually see the screen.
     */
    private void configureWebSource(String screenId, MediaSource mediaSource) {
        if (mediaSource == null) {
            return;
        }
        ManagedScreen screen = screens.get(ScreenDefinition.normalizeId(screenId));
        if (screen == null || screen.definition().source().type() != SourceType.WEB) {
            return;
        }
        mediaSource.targetSize(
                Math.max(1, screen.width()) * MapScreenDisplay.tilePixels(),
                Math.max(1, screen.height()) * MapScreenDisplay.tilePixels());
        mediaSource.targetFps(Math.max(1.0D, Math.min(20.0D, screen.definition().fps())));
        mediaSource.demand(screen::hasDesiredViewers);
    }

    private void applyWebTarget(ManagedScreen screen) {
        if (screen == null || screen.definition().source().type() != SourceType.WEB) {
            return;
        }
        MediaSource source = sources.get(sourceKey(screen.id(), screen.definition().source()));
        if (source == null) {
            return;
        }
        configureWebSource(screen.id(), source);
        MediaDecoder decoder = source.decoder();
        if (decoder instanceof WebMediaDecoder web) {
            web.resize(
                    Math.max(1, screen.width()) * MapScreenDisplay.tilePixels(),
                    Math.max(1, screen.height()) * MapScreenDisplay.tilePixels());
        }
    }

    /**
     * Detaches a screen from its media source and stops the source when no other
     * screen still uses it.
     */
    private void releaseSource(ManagedScreen screen) {
        if (screen == null) {
            return;
        }
        ScreenSource source = screen.definition().source();
        String key = sourceKey(screen.id(), source);
        MediaSource mediaSource = sources.get(key);
        if (mediaSource == null) {
            return;
        }

        mediaSource.detach(screen.id());
        if (mediaSource.screens().isEmpty()) {
            mediaSource.stop();
            sources.remove(key, mediaSource);
        }
    }

    /**
     * Moves a screen from its previous media source to a new one and releases the
     * previous source when no other screen uses it anymore.
     */
    private void rebindSource(String screenId, ScreenSource previous, ScreenSource next) {
        String previousKey = sourceKey(screenId, previous);
        String nextKey = sourceKey(screenId, next);

        MediaSource nextSource = sourceFor(screenId, next);
        nextSource.attach(screenId);
        if (nextSource.isRunning() || "error".equals(nextSource.state())) {
            nextSource.stop();
        }
        nextSource.start();

        if (previousKey.equals(nextKey)) {
            return;
        }

        MediaSource previousSource = sources.get(previousKey);
        if (previousSource == null) {
            return;
        }

        previousSource.detach(screenId);
        if (previousSource.screens().isEmpty()) {
            previousSource.stop();
            sources.remove(previousKey, previousSource);
        }
    }

    private ManagedScreen register(ScreenDefinition definition, World world) {
        ManagedScreen screen = new ManagedScreen(engine, definition, world);
        screens.put(definition.id(), screen);
        MediaSource source = sourceFor(definition.id(), definition.source());
        source.attach(definition.id());
        if (definition.enabled()) {
            source.start();
        }
        if (tableRegistered) {
            screenTable.put(definition.id(), definition.encode());
            screenTable.flushAsync();
            persistedDefinitions.put(definition.id(), definition);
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
