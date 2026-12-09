package de.jakomi1.project.screen;

import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BlockVector;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime state of a single screen (map) managed by the {@link ScreenManager}.
 */
public final class ManagedScreen {

    private ScreenEngine engine;
    private ScreenDefinition definition;
    private final World world;

    private final Set<UUID> spawnedViewers = ConcurrentHashMap.newKeySet();
    private volatile Set<UUID> desiredViewers = Set.of();
    private final AtomicReference<ScreenFrame> pendingFrame = new AtomicReference<>();
    private final AtomicBoolean forceFullFrame = new AtomicBoolean();
    private final AtomicBoolean geometryPending = new AtomicBoolean();
    private final AtomicBoolean destroyed = new AtomicBoolean();
    private final AtomicLong receivedFrames = new AtomicLong();
    private final AtomicLong renderedFrames = new AtomicLong();
    private final AtomicLong replacedFrames = new AtomicLong();
    private final AtomicLong totalRenderNanos = new AtomicLong();
    private final AtomicLong lastRenderNanos = new AtomicLong();

    private ScreenDisplay display;
    private ScreenDefinition displayDefinition;
    private volatile String lastRenderError = "none";
    private volatile double effectiveFps;
    private volatile int maxDeltaMaps;
    private volatile long lastDebugLogMillis;

    private boolean glowing;
    private boolean dithering;

    private int width;
    private int height;
    private long nextRenderNanos;

    public ManagedScreen(ScreenEngine engine, ScreenDefinition definition, World world) {
        this.engine = engine;
        this.definition = definition;
        this.world = world;
        this.width = definition.width();
        this.height = definition.height();
        this.effectiveFps = ScreenPolicy.effectiveFps(definition.fps(), false, width, height,
                ScreenPolicy.DEFAULT_RENDER_BUDGET, 0.2);
    }

    public String id() {
        return definition.id();
    }

    public ScreenDefinition definition() {
        return definition;
    }

    /**
     * Rebinds the renderer backend. Called when the manager's engine is injected
     * after the screens were created.
     */
    public void engine(ScreenEngine engine) {
        this.engine = engine;
    }

    public World world() {
        return world;
    }

    public boolean enabled() {
        return definition.enabled();
    }

    public void updateDefinition(ScreenDefinition value) {
        if (value == null) {
            return;
        }
        definition = value;
        width = value.width();
        height = value.height();
        forceFullFrame.set(true);
        reloadPerformanceSettings();

        ScreenDefinition rendered = displayDefinition;
        if (display != null && rendered != null
                && !rendered.hasSameDisplayGeometry(value)) {
            geometryPending.set(true);
        }
    }

    /**
     * @return the renderer handle of this screen, or {@code null} while no engine is bound
     */
    public ScreenDisplay display() {
        return display;
    }

    /**
     * Lazily creates the renderer handle through the bound {@link ScreenEngine}.
     * <p>
     * The engine can be injected after the screen was created, so the handle is
     * created on first use instead of in the constructor.
     */
    private ScreenDisplay ensureDisplay() {
        ScreenDisplay currentDisplay = display;
        if (currentDisplay != null) {
            return currentDisplay;
        }

        ScreenEngine currentEngine = engine;
        if (currentEngine == null || destroyed.get()) {
            return null;
        }

        try {
            ScreenDisplay created = currentEngine.create(definition);
            if (created != null) {
                display = created;
                displayDefinition = definition;
            }
            return created;
        } catch (Throwable throwable) {
            lastRenderError = throwable.getClass().getSimpleName();
            return null;
        }
    }

    public void reloadPerformanceSettings() {
        effectiveFps = ScreenPolicy.effectiveFps(
                definition.fps(),
                true,
                width,
                height,
                ScreenPolicy.DEFAULT_RENDER_BUDGET,
                0.2);
        maxDeltaMaps = 256;
    }

    public void prepareViewerResync() {
        forceFullFrame.set(true);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int pixelWidth() {
        ScreenDisplay currentDisplay = display;
        return currentDisplay == null ? 0 : currentDisplay.pixelWidth();
    }

    public int pixelHeight() {
        ScreenDisplay currentDisplay = display;
        return currentDisplay == null ? 0 : currentDisplay.pixelHeight();
    }

    public int viewers() {
        return spawnedViewers.size();
    }

    public Set<UUID> viewerIds() {
        return Set.copyOf(spawnedViewers);
    }

    public boolean hasViewers() {
        return !spawnedViewers.isEmpty();
    }

    /**
     * @return whether at least one player is currently close enough to watch the
     * screen, regardless of whether frames have already been spawned for them
     */
    public boolean hasDesiredViewers() {
        return !desiredViewers.isEmpty();
    }

    public boolean hasViewerWithPermission(String permission) {
        if (permission == null || permission.isBlank()) {
            return true;
        }
        for (UUID uuid : spawnedViewers) {
            var player = org.bukkit.Bukkit.getPlayer(uuid);
            if (player != null && player.hasPermission(permission)) {
                return true;
            }
        }
        return false;
    }

    public boolean allViewersHavePermission(String permission) {
        if (permission == null || permission.isBlank()) {
            return true;
        }
        if (spawnedViewers.isEmpty()) {
            return true;
        }
        for (UUID uuid : spawnedViewers) {
            var player = org.bukkit.Bukkit.getPlayer(uuid);
            if (player == null || !player.hasPermission(permission)) {
                return false;
            }
        }
        return true;
    }

    public void refreshViewers(List<ViewerPosition> onlinePlayers) {
        if (destroyed.get()) {
            return;
        }

        World currentWorld = world;
        BlockVector location = definition.location();

        if (!definition.enabled() || currentWorld == null || location == null) {
            desiredViewers = Set.of();
            return;
        }

        double screenX = location.getBlockX() + 0.5D;
        double screenY = location.getBlockY() + 0.5D;
        double screenZ = location.getBlockZ() + 0.5D;

        double maxDistance = definition.distance();
        double maxDistanceSquared = maxDistance * maxDistance;

        Set<UUID> shouldSee = new HashSet<>();

        for (ViewerPosition viewer : onlinePlayers) {
            if (viewer.world() == null || !viewer.world().equalsIgnoreCase(currentWorld.getName())) {
                continue;
            }
            if (!ScreenPermissions.canView(
                    org.bukkit.Bukkit.getPlayer(viewer.player()),
                    definition)) {
                continue;
            }
            double dx = viewer.x() - screenX;
            double dy = viewer.y() - screenY;
            double dz = viewer.z() - screenZ;
            if (dx * dx + dy * dy + dz * dz > maxDistanceSquared) {
                continue;
            }
            shouldSee.add(viewer.player());
        }

        desiredViewers = Set.copyOf(shouldSee);
    }

    public void removeViewer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        Set<UUID> next = new HashSet<>(desiredViewers);
        next.remove(playerId);
        desiredViewers = Set.copyOf(next);
    }

    public void offerFrame(ScreenFrame frame) {
        if (destroyed.get()) {
            return;
        }
        receivedFrames.incrementAndGet();
        ScreenFrame previous = pendingFrame.getAndSet(frame);
        if (previous != null) {
            replacedFrames.incrementAndGet();
        }
    }

    public boolean frameQueued() {
        return pendingFrame.get() != null;
    }

    public ScreenFrame pollFrame() {
        return pendingFrame.getAndSet(null);
    }

    public void flushPendingFrame(long now) {
        if (destroyed.get()) {
            pendingFrame.set(null);
            desiredViewers = Set.of();
            return;
        }

        // A stopped screen must not recreate its display (and with it frames,
        // maps or audio) just because viewers are still nearby.
        if (!definition.enabled()) {
            pendingFrame.set(null);
            desiredViewers = Set.of();
            return;
        }

        ScreenEngine currentEngine = engine;
        ScreenDisplay currentDisplay = ensureDisplay();

        if (currentDisplay == null || currentEngine == null) {
            return;
        }

        if (geometryPending.getAndSet(false)) {
            try {
                currentEngine.resize(currentDisplay, definition);
                displayDefinition = definition;
            } catch (Throwable throwable) {
                lastRenderError = throwable.getClass().getSimpleName();
            }
        }

        syncViewers(currentEngine, currentDisplay);

        // Without a viewer there is nothing to display. Do not spawn or keep any
        // frames around: the screen would otherwise leave invisible entities in
        // the world and burn CPU for an audience of zero.
        if (spawnedViewers.isEmpty()) {
            pendingFrame.set(null);
            forceFullFrame.set(false);
            return;
        }

        boolean fullFrame = forceFullFrame.get();
        if (!fullFrame && System.nanoTime() < nextRenderNanos) {
            return;
        }

        ScreenFrame frame = pendingFrame.getAndSet(null);
        forceFullFrame.set(false);

        if (frame == null) {
            return;
        }

        long interval = Math.max(50_000_000L, Math.round(1_000_000_000.0 / effectiveFps));
        nextRenderNanos = System.nanoTime() + interval;

        long renderStarted = System.nanoTime();

        try {
            currentEngine.renderFrame(currentDisplay, frame.pixels(), frame.width(), frame.height());
            long rendered = renderedFrames.incrementAndGet();
            lastRenderError = "none";
            long nowMs = System.currentTimeMillis();
            if (rendered == 1 || nowMs - lastDebugLogMillis > 5000L) {
                lastDebugLogMillis = nowMs;
                ScreenDebug.info("[Screen] " + definition.id() + " rendered=" + rendered + " viewers=" + spawnedViewers.size() + " desired=" + desiredViewers.size());
            }
        } catch (Throwable throwable) {
            lastRenderError = throwable.getClass().getSimpleName() + ":" + throwable.getMessage();
            org.bukkit.Bukkit.getLogger().warning("[Screen] " + definition.id() + " render failed: " + throwable);
        } finally {
            long elapsed = System.nanoTime() - renderStarted;
            lastRenderNanos.set(elapsed);
            totalRenderNanos.addAndGet(elapsed);
        }
    }

    private void syncViewers(ScreenEngine currentEngine, ScreenDisplay currentDisplay) {
        Set<UUID> desired = desiredViewers;

        for (UUID uuid : desired) {
            if (!spawnedViewers.add(uuid)) {
                continue;
            }
            try {
                currentEngine.spawn(currentDisplay, uuid);
            } catch (Throwable throwable) {
                lastRenderError = throwable.getClass().getSimpleName();
            }
        }

        if (spawnedViewers.isEmpty()) {
            return;
        }

        for (UUID uuid : new HashSet<>(spawnedViewers)) {
            if (desired.contains(uuid)) {
                continue;
            }
            try {
                currentEngine.despawn(currentDisplay, uuid);
            } catch (Throwable throwable) {
                lastRenderError = throwable.getClass().getSimpleName();
            }
            spawnedViewers.remove(uuid);
        }
    }

    public long receivedFrames() {
        return receivedFrames.get();
    }

    public long renderedFrames() {
        return renderedFrames.get();
    }

    public long replacedFrames() {
        return replacedFrames.get();
    }

    public long lastRenderNanos() {
        return lastRenderNanos.get();
    }

    public long averageRenderNanos() {
        long rendered = renderedFrames.get();
        return rendered == 0 ? 0 : totalRenderNanos.get() / rendered;
    }

    public String lastRenderError() {
        return lastRenderError;
    }

    public double effectiveFps() {
        return effectiveFps;
    }

    /**
     * Removes the rendered display (frames, maps, tiles) but keeps the screen
     * definition. The next {@link #flushPendingFrame(long)} recreates the
     * display, which makes {@code stop} remove every world entity while a later
     * {@code start} can still bring the same screen back.
     */
    public void clearDisplay() {
        ScreenDisplay currentDisplay = display;
        ScreenEngine currentEngine = engine;
        if (currentDisplay != null && currentEngine != null) {
            try {
                currentEngine.dispose(currentDisplay);
            } catch (Throwable throwable) {
                lastRenderError = throwable.getClass().getSimpleName();
            }
        }
        display = null;
        displayDefinition = null;
        spawnedViewers.clear();
        desiredViewers = Set.of();
        pendingFrame.set(null);
        forceFullFrame.set(false);
        geometryPending.set(false);
    }

    public void destroy() {
        if (!destroyed.compareAndSet(false, true)) {
            return;
        }
        forceFullFrame.set(false);
        geometryPending.set(false);
        spawnedViewers.clear();
        desiredViewers = Set.of();
        pendingFrame.set(null);

        ScreenDisplay currentDisplay = display;
        ScreenEngine currentEngine = engine;
        if (currentDisplay != null && currentEngine != null) {
            try {
                currentEngine.dispose(currentDisplay);
            } catch (Throwable throwable) {
                lastRenderError = throwable.getClass().getSimpleName();
            }
        }
        display = null;
        displayDefinition = null;
    }

    public void showOfflineFrame(String message) {
        if (destroyed.get()) {
            return;
        }
        int width = Math.min(pixelWidth(), 896);
        int height = Math.min(pixelHeight(), 512);
        if (width < 1 || height < 1) {
            return;
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(10, 18, 14));
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setColor(new Color(44, 212, 112));
            graphics.setFont(new Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, Math.max(24, height / 10)));
            drawCentered(graphics, message, width, height / 2 - 20);
            graphics.setColor(Color.LIGHT_GRAY);
            graphics.setFont(new Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, Math.max(14, height / 20)));
            drawCentered(graphics, message, width, height / 2 + 35);
        } finally {
            graphics.dispose();
        }
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = image.getRGB(x, y);
            }
        }
        offerFrame(new ScreenFrame(pixels, width, height));
    }

    private void drawCentered(Graphics2D graphics, String text, int width, int y) {
        int x = (width - graphics.getFontMetrics().stringWidth(text)) / 2;
        graphics.drawString(text, x, y);
    }
}
