package de.jakomi1.project.mapbrowser;

import de.jakomi1.command.CustomCommand;
import de.jakomi1.command.Commands;
import de.jakomi1.database.table.BrowserTable;
import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.sound.SoundBridge;
import de.jakomi1.scheduler.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manager which integrates map browser displays into the ProjectPlugin manager system.
 * <p>
 * The manager owns all active {@link MapBrowserDisplay} instances, registers the
 * underlying {@link CustomCommand} and keeps the render loop of every display alive.
 */
public final class MapBrowserManager implements Manager {

    private static final long PROXIMITY_CHECK_INTERVAL_TICKS = 20L;
    private static final double PROXIMITY_DISTANCE_BLOCKS = 32.0;

    private final ProjectServer server;
    private MapBrowserEngine engine;
    private Map<Integer, MapBrowserDisplay> displays = new ConcurrentHashMap<>();
    private final List<CustomCommand> commands = new ArrayList<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Map<Integer, Scheduler.Task> renderTasks = new ConcurrentHashMap<>();
    private final BrowserTable browserTable = new BrowserTable();

    private SoundBridge soundBridge;
    private boolean tableRegistered;
    private Scheduler.Task proximityTask;
    private boolean enabled;
    private String commandName = "mapbrowser";
    private String permission;

    public MapBrowserManager(ProjectServer server) {
        this.server = server;
        this.engine = null;
    }

    @Override
    public MapBrowserManager enable() {
        if (enabled) {
            return this;
        }

        enabled = true;

        if (!tableRegistered) {
            tableRegistered = true;
            browserTable.register(server.plugin());
        }

        loadPersistedDisplays();

        registerCommand(new MapBrowserCommand(this));

        proximityTask = server.scheduler().runTimer(
                this::checkProximity,
                (long) PROXIMITY_CHECK_INTERVAL_TICKS,
                (long) PROXIMITY_CHECK_INTERVAL_TICKS
        );

        server.plugin().getLogger().info("MapBrowser aktiviert.");

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        if (proximityTask != null) {
            proximityTask.cancel();
            proximityTask = null;
        }

        for (CustomCommand command : commands) {
            command.unregister(server.plugin());
        }

        commands.clear();

        stopAllRenderLoops();

        cleanupAllDisplays();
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

    public MapBrowserEngine engine() {
        return engine;
    }

    public MapBrowserManager engine(MapBrowserEngine engine) {
        this.engine = engine;
        if (engine != null) {
            for (MapBrowserDisplay display : displays.values()) {
                if (!display.hasBrowser()) {
                    MapBrowserInstance browser = engine.create(display.url(), display.width(), display.height());
                    display.setBrowser(browser);
                }
                if (display.hasBrowser()) {
                    startRenderLoop(display);
                }
            }
        }
        return this;
    }

    public MapBrowserManager commandName(String commandName) {
        this.commandName = commandName == null || commandName.isBlank() ? "mapbrowser" : commandName;
        return this;
    }

    public String commandName() {
        return commandName;
    }

    public MapBrowserManager permission(String permission) {
        this.permission = permission == null || permission.isBlank() ? null : permission;
        return this;
    }

    public String permission() {
        return permission == null ? "" : permission;
    }

    /**
     * Binds the audio bridge used for browser audio.
     */
    public MapBrowserManager soundBridge(SoundBridge soundBridge) {
        this.soundBridge = soundBridge;
        return this;
    }

    public SoundBridge soundBridge() {
        return soundBridge;
    }

    private SoundBridge activeSoundBridge() {
        SoundBridge current = soundBridge;
        if (current != null) {
            return current;
        }
        SoundBridge fromServer = server.soundBridge();
        return fromServer == null ? de.jakomi1.project.sound.NoopSoundBridge.INSTANCE : fromServer;
    }

    /**
     * Sends opus encoded browser audio to every viewer of a display.
     *
     * @return {@code true} if at least one viewer received the data
     */
    public boolean sendBrowserAudio(int id, byte[] opusAudio) {
        MapBrowserDisplay display = displays.get(id);
        if (display == null || opusAudio == null || opusAudio.length == 0) {
            return false;
        }

        SoundBridge bridge = activeSoundBridge();
        boolean sent = false;
        for (UUID viewer : display.viewers()) {
            sent |= bridge.playBrowserAudio(viewer, opusAudio);
        }
        return sent;
    }

    public boolean canUse(CommandSender sender) {
        return Commands.requirePermission(sender, permission());
    }

    public boolean canUse(CommandSender sender, String subcommand) {
        String permission = permission();
        if (permission == null || permission.isBlank()) {
            return true;
        }

        return Commands.requirePermission(
                sender,
                permission + ".command." + subcommand.toLowerCase(java.util.Locale.ROOT)
        );
    }

    public int create(Player creator, String url, BlockVector location, int width, int height) {
        if (creator == null || url == null || url.isBlank() || location == null) {
            return -1;
        }

        if (!canUse(creator)) {
            return -1;
        }

        if (width < 1) width = 1;
        if (height < 1) height = 1;

        int id = nextId.getAndIncrement();

        MapBrowserDisplay display = new MapBrowserDisplay(
                id,
                url.trim(),
                creator.getWorld(),
                location,
                width,
                height,
                1,
                creator.getFacing().getOppositeFace()
        );

        displays.put(id, display);
        persistDisplay(display);

        if (engine != null) {
            MapBrowserInstance browser = engine.create(display.url(), display.width(), display.height());
            display.setBrowser(browser);

            if (browser == null || !browser.alive()) {
                displays.remove(id);
                if (tableRegistered) {
                    browserTable.remove(id);
                    browserTable.flushAsync();
                }
                return -1;
            }

            startRenderLoop(display);
        }

        return id;
    }

    public boolean remove(int id) {
        MapBrowserDisplay display = displays.remove(id);

        if (display == null) {
            return false;
        }

        stopRenderLoop(id);

        if (tableRegistered) {
            browserTable.remove(id);
            browserTable.flushAsync();
        }

        if (engine != null && display.browser() != null) {
            engine.dispose(display.browser());
        }

        display.cleanup();

        return true;
    }

    public boolean move(int id, BlockVector location) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || location == null) {
            return false;
        }

        display.setLocation(location);
        persistDisplay(display);

        if (display.hasBrowser()) {
            engine.resize(display.browser(), display.width(), display.height());
        }

        return true;
    }

    public boolean resize(int id, int width, int height) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || width < 1 || height < 1) {
            return false;
        }

        display.setWidth(width);
        display.setHeight(height);
        persistDisplay(display);

        if (display.hasBrowser()) {
            engine.resize(display.browser(), display.width(), display.height());
        }

        return true;
    }

    public boolean scale(int id, int scale) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || scale < 1) {
            return false;
        }

        display.setScale(scale);
        persistDisplay(display);

        if (display.hasBrowser()) {
            engine.resize(display.browser(), display.width(), display.height());
        }

        return true;
    }

    public boolean setUrl(int id, String url) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || url == null || url.isBlank()) {
            return false;
        }

        MapBrowserInstance previous = display.browser();
        stopRenderLoop(id);
        if (engine != null && previous != null) {
            engine.dispose(previous);
        }

        display.setUrl(url);
        display.setBrowser(null);
        persistDisplay(display);

        if (engine != null) {
            MapBrowserInstance browser = engine.create(display.url(), display.width(), display.height());
            display.setBrowser(browser);

            if (browser == null || !browser.alive()) {
                return false;
            }

            startRenderLoop(display);
        }

        return true;
    }

    public boolean refresh(int id) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || display.browser() == null) {
            return false;
        }

        engine.reload(display.browser());

        return true;
    }

    public MapBrowserDisplay display(int id) {
        return displays.get(id);
    }

    public Map<Integer, MapBrowserDisplay> displays() {
        return displays;
    }

    public List<Integer> displayIds() {
        List<Integer> ids = new ArrayList<>(displays.keySet());
        ids.sort(Integer::compareTo);
        return ids;
    }

    public boolean hasDisplay(int id) {
        return displays.containsKey(id);
    }

    public MapBrowserDisplay findNearest(Player player, double maxDistanceBlocks) {
        if (player == null) {
            return null;
        }

        double maxDistance = maxDistanceBlocks > 0 ? maxDistanceBlocks : PROXIMITY_DISTANCE_BLOCKS;
        double maxDistanceSquared = maxDistance * maxDistance;

        MapBrowserDisplay nearest = null;
        double nearestDistanceSquared = maxDistanceSquared;

        for (MapBrowserDisplay display : displays.values()) {
            if (display.world() == null || !display.world().equals(player.getWorld())) {
                continue;
            }

            double dx = player.getLocation().getX() - display.location().getBlockX();
            double dy = player.getLocation().getY() - display.location().getBlockY();
            double dz = player.getLocation().getZ() - display.location().getBlockZ();

            double distanceSquared = dx * dx + dy * dy + dz * dz;

            if (distanceSquared > maxDistanceSquared) {
                continue;
            }

            if (nearest == null || distanceSquared < nearestDistanceSquared) {
                nearest = display;
                nearestDistanceSquared = distanceSquared;
            }
        }

        return nearest;
    }

    public boolean sendInput(int id, String text) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || display.browser() == null || text == null || text.isBlank()) {
            return false;
        }

        engine.sendInput(display.browser(), text);

        return true;
    }

    public boolean sendKey(int id, String keyName, String action) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || display.browser() == null) {
            return false;
        }

        Integer keyCode = KeyMap.getKeyCode(keyName);

        if (keyCode == null) {
            return false;
        }

        String normalizedAction = action == null ? "" : action.toLowerCase(java.util.Locale.ROOT);
        if (!List.of("pressdown", "pressup", "click").contains(normalizedAction)) {
            return false;
        }

        engine.handleKey(display.browser(), keyCode, normalizedAction);

        return true;
    }

    public boolean executeJavaScript(int id, String script) {
        MapBrowserDisplay display = displays.get(id);

        if (display == null || display.browser() == null || script == null || script.isBlank()) {
            return false;
        }

        engine.executeJavaScript(display.browser(), script);

        return true;
    }

    public void cleanupAllDisplays() {
        for (MapBrowserDisplay display : displays.values()) {
            stopRenderLoop(display.id());

            if (engine != null && display.browser() != null) {
                engine.dispose(display.browser());
            }

            display.cleanup();
        }

        displays.clear();
    }

    public boolean cleanupDisplay(int id) {
        return remove(id);
    }

    private void loadPersistedDisplays() {
        for (Integer id : browserTable.keys()) {
            MapBrowserDisplay display = MapBrowserDisplay.decode(browserTable.get(id));
            if (display == null) {
                continue;
            }

            displays.put(display.id(), display);
            nextId.updateAndGet(current -> Math.max(current, display.id() + 1));

            if (engine == null) {
                continue;
            }

            MapBrowserInstance browser = engine.create(display.url(), display.width(), display.height());
            display.setBrowser(browser);

            if (browser != null && browser.alive()) {
                startRenderLoop(display);
            }
        }
    }

    private void persistDisplay(MapBrowserDisplay display) {
        if (!tableRegistered || display == null) {
            return;
        }
        browserTable.put(display.id(), display.encode());
        browserTable.flushAsync();
    }

    private void checkProximity() {
        if (displays.isEmpty()) {
            return;
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            server.scheduler().runEntity(player, () -> checkProximity(player));
        }
    }

    private void checkProximity(Player player) {
        if (player == null || !player.isOnline() || displays.isEmpty()) {
            return;
        }

        MapBrowserDisplay target = null;
        double targetDistanceSquared = -1;

        for (MapBrowserDisplay display : displays.values()) {
            if (display.world() == null || !display.world().equals(player.getWorld())) {
                continue;
            }

            double dx = player.getLocation().getX() - display.location().getBlockX();
            double dy = player.getLocation().getY() - display.location().getBlockY();
            double dz = player.getLocation().getZ() - display.location().getBlockZ();

            double distanceSquared = dx * dx + dy * dy + dz * dz;

            if (distanceSquared > PROXIMITY_DISTANCE_BLOCKS * PROXIMITY_DISTANCE_BLOCKS) {
                continue;
            }

            if (target == null || distanceSquared < targetDistanceSquared) {
                target = display;
                targetDistanceSquared = distanceSquared;
            }
        }

        if (target == null) {
            for (MapBrowserDisplay display : displays.values()) {
                display.removeViewer(player.getUniqueId());
            }
            return;
        }

        if (!target.hasViewer(player.getUniqueId())) {
            target.addViewer(player.getUniqueId());
        }
    }

    private void startRenderLoop(MapBrowserDisplay display) {
        if (engine == null || display == null || renderTasks.containsKey(display.id())) {
            return;
        }

        Scheduler.Task task = server.scheduler().runAsyncTimer(() -> {
            MapBrowserInstance browser = display.browser();

            if (browser == null || !browser.alive()) {
                stopRenderLoop(display.id());
                return;
            }

            int[] pixels = engine.pixelData(browser);
            int width = engine.pixelWidth(browser);
            int height = engine.pixelHeight(browser);
            int scale = display.scale();

            int scaledWidth = Math.max(1, width / Math.max(1, scale));
            int scaledHeight = Math.max(1, height / Math.max(1, scale));

            int[] scaledPixels = scaledWidth * scaledHeight >= pixels.length
                    ? pixels
                    : scalePixels(pixels, width, height, scale);

            for (UUID viewer : display.viewers()) {
                Player player = Bukkit.getPlayer(viewer);

                if (player == null) {
                    continue;
                }

                // Dispatching to the player's region keeps rendering Folia-safe.
                server.scheduler().runEntity(player, () -> {
                    if (player.isOnline()) {
                        engine.renderFrame(browser, scaledPixels, scaledWidth, scaledHeight, player);
                    }
                });
            }
        }, 0L, 2L);

        renderTasks.put(display.id(), task);
    }

    private void stopRenderLoop(int id) {
        Scheduler.Task task = renderTasks.remove(id);

        if (task != null) {
            task.cancel();
        }
    }

    private void stopAllRenderLoops() {
        for (MapBrowserDisplay display : displays.values()) {
            stopRenderLoop(display.id());
        }

        renderTasks.clear();
    }

    public static int[] scalePixels(int[] originalPixelData, int originalWidth, int originalHeight, int scale) {
        if (scale < 1) {
            throw new IllegalArgumentException("Scale factor must be 1 or greater.");
        }

        if (originalPixelData.length != originalWidth * originalHeight) {
            throw new IllegalArgumentException("Original pixel data array length does not match the provided dimensions.");
        }

        if (scale == 1) {
            return originalPixelData.clone();
        }

        int newWidth = originalWidth / scale;
        int newHeight = originalHeight / scale;

        int[] scaledPixelData = new int[newWidth * newHeight];

        for (int y = 0; y < newHeight; y++) {
            for (int x = 0; x < newWidth; x++) {
                int originalX = x * scale;
                int originalY = y * scale;
                int originalIndex = originalY * originalWidth + originalX;
                int scaledIndex = y * newWidth + x;
                scaledPixelData[scaledIndex] = originalPixelData[originalIndex];
            }
        }

        return scaledPixelData;
    }

    private void registerCommand(CustomCommand command) {
        command.register(server.plugin());
        commands.add(command);
    }
}
