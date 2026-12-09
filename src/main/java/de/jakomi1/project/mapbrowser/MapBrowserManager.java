package de.jakomi1.project.mapbrowser;

import de.jakomi1.command.Commands;
import de.jakomi1.command.CustomCommand;
import de.jakomi1.database.table.BrowserTable;
import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.screen.ScreenDefinition;
import de.jakomi1.project.screen.ScreenSource;
import de.jakomi1.project.screen.SourceType;
import de.jakomi1.project.sound.NoopSoundBridge;
import de.jakomi1.project.sound.SoundBridge;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manager which integrates the in-game web browser into the ProjectPlugin
 * manager system.
 * <p>
 * Each browser display is backed by a regular screen with a {@link SourceType#WEB}
 * source. This gives browsers the exact same map wall, viewer gating, cleanup,
 * persistence and audio plumbing as every other screen, while the actual page is
 * rendered by {@code WebMediaDecoder} (JavaFX WebView).
 * <p>
 * The integer display ids of the public map browser command are mapped onto the
 * string screen ids {@code browser-<id>}. Existing rows of the legacy browser
 * table are migrated once on enable.
 */
public final class MapBrowserManager implements Manager {

    private static final String SCREEN_PREFIX = "browser-";
    private static final double PROXIMITY_DISTANCE_BLOCKS = 32.0D;
    private static final int TILE_PIXELS = 128;

    private final ProjectServer server;
    private MapBrowserEngine engine;
    private final List<CustomCommand> commands = new ArrayList<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Map<Integer, Integer> scales = new ConcurrentHashMap<>();
    private final BrowserTable browserTable = new BrowserTable();

    private SoundBridge soundBridge;
    private boolean tableRegistered;
    private boolean enabled;
    private String commandName = "mapbrowser";
    private String permission;

    public MapBrowserManager(ProjectServer server) {
        this.server = server;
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

        migrateLegacyDisplays();
        rebuildDisplayIds();

        registerCommand(new MapBrowserCommand(this));

        server.plugin().getLogger().info("MapBrowser aktiviert.");

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        for (CustomCommand command : commands) {
            command.unregister(server.plugin());
        }
        commands.clear();

        // The displays are persisted screens and are deliberately kept. The
        // screen manager stops their sources and removes their world entities.
        scales.clear();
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

    /**
     * Kept for API compatibility. The browser is implemented by the screen
     * subsystem now, therefore an external engine is no longer required.
     */
    public MapBrowserManager engine(MapBrowserEngine engine) {
        this.engine = engine;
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
        return fromServer == null ? NoopSoundBridge.INSTANCE : fromServer;
    }

    /**
     * Sends opus encoded browser audio to every viewer of a display.
     */
    public boolean sendBrowserAudio(int id, byte[] opusAudio) {
        MapBrowserDisplay display = display(id);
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

    // ------------------------------------------------------------------
    // display lifecycle
    // ------------------------------------------------------------------

    public int create(Player creator, String url, BlockVector location, int width, int height) {
        return create((CommandSender) creator, url, location, width, height);
    }

    /**
     * Creates a browser display for any command sender. Players choose the world
     * and facing automatically; the console (or RCON) uses the main world and
     * faces south, which makes browser screens scriptable from automation.
     */
    public int create(CommandSender creator, String url, BlockVector location, int width, int height) {
        if (creator == null || url == null || url.isBlank() || location == null) {
            return -1;
        }

        if (!canUse(creator)) {
            return -1;
        }

        if (width < 1) {
            width = 1;
        }
        if (height < 1) {
            height = 1;
        }

        World world;
        BlockFace facing;

        if (creator instanceof Player player) {
            world = player.getWorld();
            facing = player.getFacing().getOppositeFace();
        } else {
            world = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
            facing = BlockFace.SOUTH;
        }

        if (world == null) {
            return -1;
        }

        int id = allocateId();
        String screenId = screenId(id);

        boolean created = server.screens().createScreen(
                screenId,
                ScreenSource.web(url.trim()),
                world,
                location,
                width,
                height,
                facing);

        if (!created) {
            return -1;
        }

        scales.put(id, 1);
        server.screens().startScreen(screenId);
        return id;
    }

    public boolean remove(int id) {
        scales.remove(id);
        return server.screens().removeScreen(screenId(id));
    }

    public boolean move(int id, BlockVector location) {
        ScreenDefinition definition = definition(id);
        if (definition == null || location == null) {
            return false;
        }
        World world = Bukkit.getWorld(definition.world());
        if (world == null) {
            return false;
        }
        boolean moved = server.screens().updateScreenGeometry(
                screenId(id), world, location, definition.width(), definition.height(), definition.facing());
        if (moved) {
            applyScale(id);
        }
        return moved;
    }

    public boolean resize(int id, int width, int height) {
        ScreenDefinition definition = definition(id);
        if (definition == null || width < 1 || height < 1) {
            return false;
        }
        World world = Bukkit.getWorld(definition.world());
        if (world == null) {
            return false;
        }
        boolean resized = server.screens().updateScreenGeometry(
                screenId(id), world, definition.location(), width, height, definition.facing());
        if (resized) {
            applyScale(id);
        }
        return resized;
    }

    /**
     * The scale lowers the browser render resolution while the physical wall
     * stays the same. A scale of 2 renders half as many pixels per axis.
     */
    public boolean scale(int id, int scale) {
        if (definition(id) == null || scale < 1) {
            return false;
        }
        scales.put(id, scale);
        return applyScale(id);
    }

    private boolean applyScale(int id) {
        ScreenDefinition definition = definition(id);
        if (definition == null) {
            return false;
        }
        int scale = Math.max(1, scales.getOrDefault(id, 1));
        int width = Math.max(1, definition.width() * TILE_PIXELS / scale);
        int height = Math.max(1, definition.height() * TILE_PIXELS / scale);
        return server.screens().setWebResolution(screenId(id), width, height);
    }

    public boolean setUrl(int id, String url) {
        if (definition(id) == null || url == null || url.isBlank()) {
            return false;
        }
        String screenId = screenId(id);
        boolean changed = server.screens().setScreenSource(screenId, ScreenSource.web(url.trim()));
        if (!changed) {
            return false;
        }
        server.screens().startScreen(screenId);
        applyScale(id);
        return true;
    }

    public boolean refresh(int id) {
        return definition(id) != null && server.screens().webReload(screenId(id));
    }

    // ------------------------------------------------------------------
    // queries
    // ------------------------------------------------------------------

    public MapBrowserDisplay display(int id) {
        ScreenDefinition definition = definition(id);
        if (definition == null) {
            return null;
        }
        World world = Bukkit.getWorld(definition.world());
        MapBrowserDisplay display = new MapBrowserDisplay(
                id,
                definition.source().value(),
                world,
                definition.location(),
                definition.width(),
                definition.height(),
                Math.max(1, scales.getOrDefault(id, 1)),
                definition.facing());
        for (UUID viewer : server.screens().screenViewerIds(screenId(id))) {
            display.addViewer(viewer);
        }
        return display;
    }

    public Map<Integer, MapBrowserDisplay> displays() {
        List<Integer> ids = displayIds();
        Map<Integer, MapBrowserDisplay> result = new LinkedHashMap<>();
        for (int id : ids) {
            MapBrowserDisplay display = display(id);
            if (display != null) {
                result.put(id, display);
            }
        }
        return result;
    }

    public List<Integer> displayIds() {
        List<Integer> ids = new ArrayList<>();
        for (String screenId : server.screens().screenIds()) {
            Integer id = parseDisplayId(screenId);
            if (id != null) {
                ids.add(id);
            }
        }
        ids.sort(Integer::compareTo);
        return ids;
    }

    public boolean hasDisplay(int id) {
        return definition(id) != null;
    }

    public int viewerCount(int id) {
        return definition(id) == null ? 0 : server.screens().screenViewerCount(screenId(id));
    }

    public MapBrowserDisplay findNearest(Player player, double maxDistanceBlocks) {
        if (player == null) {
            return null;
        }

        double maxDistance = maxDistanceBlocks > 0 ? maxDistanceBlocks : PROXIMITY_DISTANCE_BLOCKS;
        double maxDistanceSquared = maxDistance * maxDistance;

        int nearestId = -1;
        double nearestDistanceSquared = maxDistanceSquared;

        for (int id : displayIds()) {
            ScreenDefinition definition = definition(id);
            if (definition == null || definition.location() == null) {
                continue;
            }
            if (!player.getWorld().getName().equalsIgnoreCase(definition.world())) {
                continue;
            }

            double dx = player.getLocation().getX() - definition.location().getBlockX();
            double dy = player.getLocation().getY() - definition.location().getBlockY();
            double dz = player.getLocation().getZ() - definition.location().getBlockZ();
            double distanceSquared = dx * dx + dy * dy + dz * dz;

            if (distanceSquared > maxDistanceSquared) {
                continue;
            }

            if (nearestId < 0 || distanceSquared < nearestDistanceSquared) {
                nearestId = id;
                nearestDistanceSquared = distanceSquared;
            }
        }

        return nearestId < 0 ? null : display(nearestId);
    }

    // ------------------------------------------------------------------
    // interaction
    // ------------------------------------------------------------------

    public boolean sendInput(int id, String text) {
        return definition(id) != null && server.screens().webInput(screenId(id), text);
    }

    public boolean sendKey(int id, String keyName, String action) {
        if (definition(id) == null || KeyMap.getKeyCode(keyName) == null) {
            return false;
        }
        String normalizedAction = action == null ? "" : action.toLowerCase(java.util.Locale.ROOT);
        if (!List.of("pressdown", "pressup", "click").contains(normalizedAction)) {
            return false;
        }
        return server.screens().webKey(screenId(id), keyName, normalizedAction);
    }

    public boolean executeJavaScript(int id, String script) {
        return definition(id) != null && server.screens().webScript(screenId(id), script);
    }

    public boolean click(int id, double xRatio, double yRatio, String button) {
        return definition(id) != null && server.screens().webClick(screenId(id), xRatio, yRatio, button);
    }

    public void cleanupAllDisplays() {
        // Screens are persisted definitions. Removing world entities and stopping
        // browser sources is handled by the screen manager.
        scales.clear();
    }

    public boolean cleanupDisplay(int id) {
        return remove(id);
    }

    // ------------------------------------------------------------------
    // persistence / migration
    // ------------------------------------------------------------------

    /**
     * Moves rows of the legacy browser table into regular web screens. Runs at
     * most once per row; successfully migrated rows are deleted.
     */
    private void migrateLegacyDisplays() {
        if (!tableRegistered) {
            return;
        }
        for (Integer id : browserTable.keys()) {
            MapBrowserDisplay legacy = MapBrowserDisplay.decode(browserTable.get(id));
            if (legacy == null) {
                continue;
            }
            String screenId = screenId(id);
            if (!server.screens().hasScreen(screenId)) {
                boolean created = server.screens().createScreen(
                        screenId,
                        ScreenSource.web(legacy.url()),
                        legacy.world(),
                        legacy.location(),
                        legacy.width(),
                        legacy.height(),
                        legacy.facing());
                if (!created) {
                    continue;
                }
                server.screens().startScreen(screenId);
            }
            browserTable.remove(id);
            browserTable.flushAsync();
        }
    }

    private void rebuildDisplayIds() {
        int max = 0;
        for (String screenId : server.screens().screenIds()) {
            Integer id = parseDisplayId(screenId);
            if (id != null) {
                max = Math.max(max, id);
            }
        }
        final int highest = max;
        nextId.updateAndGet(current -> Math.max(current, highest + 1));
    }

    private int allocateId() {
        while (true) {
            int id = nextId.getAndIncrement();
            if (!server.screens().hasScreen(screenId(id))) {
                return id;
            }
        }
    }

    private ScreenDefinition definition(int id) {
        ScreenDefinition definition = server.screens().screenDefinition(screenId(id));
        if (definition == null || definition.source().type() != SourceType.WEB) {
            return null;
        }
        return definition;
    }

    private static String screenId(int id) {
        return SCREEN_PREFIX + id;
    }

    private static Integer parseDisplayId(String screenId) {
        if (screenId == null || !screenId.startsWith(SCREEN_PREFIX)) {
            return null;
        }
        try {
            return Integer.parseInt(screenId.substring(SCREEN_PREFIX.length()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void registerCommand(CustomCommand command) {
        command.register(server.plugin());
        commands.add(command);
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
}
