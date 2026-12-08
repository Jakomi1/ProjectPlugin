package de.jakomi1.project.screen;

import de.jakomi1.scheduler.Scheduler;
import org.bukkit.Bukkit;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * Playback controller which drives screens through playlists, events and queues.
 */
public final class PlaybackController {

    private static final long RETRY_MILLIS = 5_000;

    private final ScreenManager manager;
    private final Random random = new Random();
    private final Map<String, RuntimeState> states = new HashMap<>();
    private Map<String, Playlist> playlists = Map.of();
    private Map<String, EventDefinition> events = Map.of();
    private Scheduler.Task task;
    private boolean running;

    public PlaybackController(ScreenManager manager) {
        this.manager = manager;
    }

    public void reload() {
        playlists = manager.playlists();
        events = manager.events();
        states.clear();
    }

    /**
     * Reads the playlists and events from the plugin configuration into the
     * {@link ScreenManager} and refreshes the runtime state afterwards.
     * <p>
     * This is the single entry point used on enable and on {@code /screen reload},
     * so configuration changes are picked up without a server restart.
     */
    public void loadDefinitions() {
        Map<String, Playlist> loadedPlaylists = readPlaylists();
        Map<String, EventDefinition> loadedEvents = readEvents();

        manager.playlists().clear();
        manager.playlists().putAll(loadedPlaylists);
        manager.events().clear();
        manager.events().putAll(loadedEvents);

        reload();
    }

    public void start() {
        if (task != null) {
            return;
        }
        task = manager.server().scheduler().runTimer(
                this::tick,
                20L,
                Math.max(1L, (long) (manager.defaultPlaybackTickSeconds() * 20L)));
        running = true;
        tick();
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        running = false;
    }

    public boolean isRunning() {
        return running;
    }

    public List<String> playlistIds() {
        return playlists.keySet().stream().sorted().toList();
    }

    public List<String> eventIds() {
        return events.keySet().stream().sorted().toList();
    }

    public PlaybackSnapshot snapshot(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        ScreenDefinition definition = manager.screenDefinition(screen);
        RuntimeState state = states.get(screen);
        if (definition == null || state == null) {
            return PlaybackSnapshot.direct(reason("direct"));
        }
        long remaining = state.nextSwitchMillis == Long.MAX_VALUE ? -1
                : Math.max(0, state.nextSwitchMillis - System.currentTimeMillis());
        String mode = state.activeEvent != null ? "event"
                : definition.playlist().isBlank() ? "direct" : "playlist";
        String controller = state.activeEvent != null ? state.activeEvent.eventId
                : definition.playlist().isBlank() ? "screen" : definition.playlist();
        return new PlaybackSnapshot(mode, state.currentItemLabel(), state.nextLabel(),
                controller, state.reason.isBlank() ? reason("waiting") : state.reason,
                remaining, state.paused, state.repeat,
                List.copyOf(state.queue.stream().map(QueuedPlayback::label).toList()),
                List.copyOf(state.history));
    }

    public List<PlaybackItemView> playlistItems(String playlistId) {
        Playlist playlist = playlists.get(ScreenDefinition.normalizeId(playlistId));
        if (playlist == null) {
            return List.of();
        }
        long total = playlist.items().stream().filter(PlaybackItem::enabled)
                .mapToLong(PlaybackItem::weight).sum();
        return playlist.items().stream().map(item -> item.view(total)).toList();
    }

    public List<PlaybackItemView> eventItems(String eventId) {
        EventDefinition event = events.get(ScreenDefinition.normalizeId(eventId));
        if (event == null) {
            return List.of();
        }
        return event.sequence().stream().map(item -> item.view(0)).toList();
    }

    public Map<String, Integer> simulate(String playlistId, int selections) {
        Playlist playlist = playlists.get(ScreenDefinition.normalizeId(playlistId));
        if (playlist == null || selections < 1) {
            return Map.of();
        }
        List<PlaybackItem> eligible = playlist.items().stream()
                .filter(PlaybackItem::enabled).toList();
        long total = eligible.stream().mapToLong(PlaybackItem::weight).sum();
        if (total < 1) {
            return Map.of();
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        eligible.forEach(item -> result.put(item.id(), 0));
        for (int iteration = 0; iteration < selections; iteration++) {
            long roll = random.nextLong(total);
            for (PlaybackItem item : eligible) {
                roll -= item.weight();
                if (roll < 0) {
                    result.compute(item.id(), (ignored, count) -> count + 1);
                    break;
                }
            }
        }
        return Map.copyOf(result);
    }

    public String explainEligibility(String screenId, String playlistId, String itemId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        Playlist playlist = playlists.get(ScreenDefinition.normalizeId(playlistId));
        if (playlist == null) {
            return "Playlist is not loaded.";
        }
        PlaybackItem item = playlist.items().stream()
                .filter(candidate -> candidate.id().equals(ScreenDefinition.normalizeId(itemId)))
                .findFirst().orElse(null);
        if (item == null) {
            return "Item is not loaded.";
        }
        if (!item.enabled()) {
            return "Blocked: the item is disabled.";
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        long cooldown = state.cooldownUntilMillis(item.key()) - System.currentTimeMillis();
        if (cooldown > 0) {
            return "Blocked: cooldown has " + Math.max(1, cooldown / 1000) + "s remaining.";
        }
        List<String> failures = item.conditions().failures(manager, screen);
        if (!failures.isEmpty()) {
            return "Blocked: " + String.join("; ", failures);
        }
        if (state.recentKeys(playlist.historyWindow()).contains(item.key())) {
            return "Temporarily excluded by the last-" + playlist.historyWindow() + " anti-repeat window.";
        }
        return "Eligible now. It has weight " + item.weight() + " and may be selected on the next weighted roll.";
    }

    public boolean pause(String screenId, boolean paused) {
        String screen = ScreenDefinition.normalizeId(screenId);
        if (manager.screenDefinition(screen) == null) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.paused = paused;
        state.reason = reason(paused ? "held" : "active");
        return true;
    }

    public boolean toggleRepeat(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        if (manager.screenDefinition(screen) == null) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.repeat = !state.repeat;
        state.reason = reason(state.repeat ? "repeat-on" : "repeat-off");
        return state.repeat;
    }

    public boolean skip(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        ScreenDefinition definition = manager.screenDefinition(screen);
        if (definition == null) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.repeat = false;
        state.nextSwitchMillis = 0;
        state.reason = reason("skipped");
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public boolean queue(String screenId, ScreenSource source, String label, long durationMillis,
                         boolean playNow) {
        String screen = ScreenDefinition.normalizeId(screenId);
        if (manager.screenDefinition(screen) == null || source == null || !source.isValid()) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        QueuedPlayback queued = new QueuedPlayback(source,
                label == null || label.isBlank() ? source.displayValue() : label,
                Math.max(1_000, durationMillis));
        if (playNow) {
            state.queue.addFirst(queued);
            state.nextSwitchMillis = 0;
            tickScreen(screen, System.currentTimeMillis());
        } else {
            state.queue.addLast(queued);
        }
        return true;
    }

    public boolean clearQueue(String screenId) {
        RuntimeState state = states.get(ScreenDefinition.normalizeId(screenId));
        if (state == null) {
            return false;
        }
        state.queue.clear();
        return true;
    }

    public boolean removeQueued(String screenId, int index) {
        RuntimeState state = states.get(ScreenDefinition.normalizeId(screenId));
        if (state == null || index < 0 || index >= state.queue.size()) return false;
        List<QueuedPlayback> values = new ArrayList<>(state.queue);
        values.remove(index);
        state.queue.clear();
        state.queue.addAll(values);
        return true;
    }

    public boolean moveQueued(String screenId, int index, int direction) {
        RuntimeState state = states.get(ScreenDefinition.normalizeId(screenId));
        if (state == null) return false;
        List<QueuedPlayback> values = new ArrayList<>(state.queue);
        int target = index + direction;
        if (index < 0 || index >= values.size() || target < 0 || target >= values.size()) {
            return false;
        }
        QueuedPlayback item = values.remove(index);
        values.add(target, item);
        state.queue.clear();
        state.queue.addAll(values);
        return true;
    }

    public boolean playQueuedNow(String screenId, int index) {
        String screen = ScreenDefinition.normalizeId(screenId);
        RuntimeState state = states.get(screen);
        if (state == null) return false;
        List<QueuedPlayback> values = new ArrayList<>(state.queue);
        if (index < 0 || index >= values.size()) return false;
        QueuedPlayback item = values.remove(index);
        values.addFirst(item);
        state.queue.clear();
        state.queue.addAll(values);
        state.paused = false;
        state.nextSwitchMillis = 0;
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public boolean returnToAutomation(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        ScreenDefinition definition = manager.screenDefinition(screen);
        if (definition == null) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.activeEvent = null;
        state.queue.clear();
        state.paused = false;
        state.repeat = false;
        state.nextSwitchMillis = 0;
        state.reason = reason("returned");
        if (definition.playlist().isBlank()) {
            return manager.restoreConfiguredSource(screen);
        }
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public boolean setPlaylist(String screenId, String playlistId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        String playlist = ScreenDefinition.normalizeId(playlistId);
        if (manager.screenDefinition(screen) == null || !playlists.containsKey(playlist)) {
            return false;
        }
        if (!manager.applyPlaylistSetting(screen, playlist)) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.activeEvent = null;
        state.nextSwitchMillis = 0;
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public boolean clearPlaylist(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        if (manager.screenDefinition(screen) == null) {
            return false;
        }
        if (!manager.applyPlaylistSetting(screen, "")) {
            return false;
        }
        states.remove(screen);
        return manager.restoreConfiguredSource(screen);
    }

    public boolean playEvent(String screenId, String eventId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        String event = ScreenDefinition.normalizeId(eventId);
        EventDefinition requested = events.get(event);
        if (manager.screenDefinition(screen) == null
                || requested == null
                || requested.sequence().isEmpty()) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        if (state.activeEvent != null) {
            EventDefinition current = events.get(state.activeEvent.eventId);
            if (current != null && current.priority() > requested.priority()) {
                state.reason = reason("event-rejected",
                        "event", requested.id(), "current", current.id());
                state.addHistory("REJECTED EVENT " + requested.id() + " - " + state.reason);
                return false;
            }
        }
        state.activeEvent = new EventPlayback(event);
        state.paused = false;
        state.reason = reason("event-control",
                "event", event, "priority", requested.priority());
        state.addHistory("START EVENT " + event);
        state.nextSwitchMillis = 0;
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public boolean stopEvent(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        if (manager.screenDefinition(screen) == null) {
            return false;
        }
        RuntimeState state = states.computeIfAbsent(screen, ignored -> new RuntimeState());
        state.activeEvent = null;
        state.nextSwitchMillis = 0;
        ScreenDefinition definition = manager.screenDefinition(screen);
        if (definition == null) {
            return false;
        }
        if (definition.playlist().isBlank()) {
            return manager.restoreConfiguredSource(screen);
        }
        tickScreen(screen, System.currentTimeMillis());
        return true;
    }

    public void clearRuntime(String screenId) {
        states.remove(ScreenDefinition.normalizeId(screenId));
    }

    public void resetRuntime(String screenId) {
        RuntimeState state = states.get(ScreenDefinition.normalizeId(screenId));
        if (state != null) {
            state.nextSwitchMillis = 0;
        }
    }

    public String description(String screenId) {
        String screen = ScreenDefinition.normalizeId(screenId);
        ScreenDefinition definition = manager.screenDefinition(screen);
        RuntimeState state = states.get(screen);
        if (state != null && state.activeEvent != null) {
            return manager.messages().plain("playback.event-status",
                    "event", state.activeEvent.eventId,
                    "item", state.currentItemLabel());
        }
        if (definition != null && !definition.playlist().isBlank()) {
            return manager.messages().plain("playback.playlist-status",
                    "playlist", definition.playlist(),
                    "item", state == null ? manager.messages().plain("common.none")
                            : state.currentItemLabel());
        }
        return manager.messages().plain("playback.direct");
    }

    public void tick() {
        long now = System.currentTimeMillis();
        for (String id : manager.screenIds()) {
            tickScreen(id, now);
        }
    }

    private void tickScreen(String screenId, long now) {
        ScreenDefinition definition = manager.screenDefinition(screenId);
        if (definition == null || !definition.enabled()) {
            return;
        }
        RuntimeState state = states.computeIfAbsent(screenId, ignored -> new RuntimeState());
        if (state.paused) {
            return;
        }
        if (state.repeat && state.currentSource != null && now >= state.nextSwitchMillis) {
            manager.switchRuntimeSource(screenId, state.currentSource);
            state.nextSwitchMillis = now + state.currentDurationMillis;
            state.reason = reason("repeat-selected");
            return;
        }
        if (state.activeEvent != null) {
            if (now >= state.nextSwitchMillis) {
                tickEvent(screenId, definition, state, now);
            }
            return;
        }
        if (!state.queue.isEmpty() && now >= state.nextSwitchMillis) {
            playQueued(screenId, state, now);
            return;
        }
        if (definition.playlist().isBlank()) {
            return;
        }
        if (now >= state.nextSwitchMillis) {
            tickPlaylist(screenId, definition, state, now);
        }
    }

    private void playQueued(String screenId, RuntimeState state, long now) {
        QueuedPlayback queued = state.queue.pollFirst();
        if (queued == null || !manager.switchRuntimeSource(screenId, queued.source())) {
            state.reason = reason("queue-failed");
            state.nextSwitchMillis = now + RETRY_MILLIS;
            return;
        }
        state.currentItem = "queue:" + queued.label();
        state.currentLabel = queued.label();
        state.currentSource = queued.source();
        state.currentDurationMillis = queued.durationMillis();
        state.nextSwitchMillis = now + queued.durationMillis();
        state.reason = reason("queued");
        state.addHistory("QUEUE " + queued.label());
    }

    private void tickEvent(String screenId, ScreenDefinition definition, RuntimeState state, long now) {
        EventDefinition event = events.get(state.activeEvent.eventId);
        if (event == null || state.activeEvent.index >= event.sequence().size()) {
            finishEvent(screenId, definition, state, now);
            return;
        }
        PlaybackItem item = event.sequence().get(state.activeEvent.index++);
        if ("branch".equals(item.type())) {
            boolean passed = item.conditions().matches(manager, screenId);
            String targetEvent = passed ? item.actionValue() : item.target();
            if (events.containsKey(targetEvent)) {
                state.activeEvent = new EventPlayback(targetEvent);
                state.nextSwitchMillis = now;
                state.reason = reason("branch-selected", "branch", item.id(), "event", targetEvent, "result", passed ? "passed" : "failed");
                state.addHistory("BRANCH " + item.id() + " -> " + targetEvent);
            } else {
                state.reason = reason("branch-missing",
                        "branch", item.id(), "event", targetEvent);
                state.nextSwitchMillis = now;
            }
            return;
        }
        if ("wait-stream".equals(item.type())) {
            ScreenHealth health = manager.screenHealth(screenId);
            if (health == null || !"live".equalsIgnoreCase(health.state())) {
                state.activeEvent.index--;
                state.reason = reason("wait-stream");
                state.nextSwitchMillis = now + 1_000;
                return;
            }
        }
        if (!item.enabled() || !item.conditions().matches(manager, screenId)) {
            if (item.type().startsWith("wait-")) {
                state.activeEvent.index--;
                state.reason = reason("wait-conditions", "item", item.id());
                state.nextSwitchMillis = now + 1_000;
                return;
            }
            state.reason = reason("step-skipped", "item", item.id());
            state.nextSwitchMillis = now;
            return;
        }
        if (!playItem(screenId, item, state, now)) {
            state.nextSwitchMillis = now + RETRY_MILLIS;
        }
    }

    private void finishEvent(String screenId, ScreenDefinition definition, RuntimeState state, long now) {
        state.activeEvent = null;
        state.nextSwitchMillis = 0;
        if (definition.playlist().isBlank()) {
            manager.restoreConfiguredSource(screenId);
            state.currentItem = manager.messages().plain("playback.direct");
            state.nextSwitchMillis = Long.MAX_VALUE;
            return;
        }
        tickPlaylist(screenId, definition, state, now);
    }

    private void tickPlaylist(String screenId, ScreenDefinition definition, RuntimeState state, long now) {
        Playlist playlist = playlists.get(definition.playlist());
        if (playlist == null || playlist.items().isEmpty()) {
            manager.restoreConfiguredSource(screenId);
            state.currentItem = manager.messages().plain("playback.fallback");
            state.nextSwitchMillis = now + RETRY_MILLIS;
            return;
        }
        PlaybackItem item = selectItem(screenId, playlist, state, now);
        if (item == null) {
            manager.restoreConfiguredSource(screenId);
            state.currentItem = manager.messages().plain("playback.fallback");
            state.nextSwitchMillis = now + RETRY_MILLIS;
            return;
        }
        if (!playItem(screenId, item, state, now)) {
            state.nextSwitchMillis = now + RETRY_MILLIS;
        }
    }

    private PlaybackItem selectItem(String screenId, Playlist playlist, RuntimeState state, long now) {
        List<PlaybackItem> eligible = new ArrayList<>(playlist.items().size());
        for (PlaybackItem item : playlist.items()) {
            if (item.enabled() && item.conditions().matches(manager, screenId)
                    && state.cooldownUntilMillis(item.key()) <= now) {
                eligible.add(item);
            }
        }
        if (eligible.size() > 1 && playlist.historyWindow() > 0) {
            List<String> recent = state.recentKeys(playlist.historyWindow());
            eligible.removeIf(item -> recent.contains(item.key()));
        }
        if (eligible.size() > 1 && playlist.categoryHistoryWindow() > 0) {
            List<String> recentCategories = state.recentCategories.stream()
                    .limit(playlist.categoryHistoryWindow()).toList();
            List<PlaybackItem> categoryFiltered = eligible.stream()
                    .filter(item -> item.category() == null || item.category().isBlank()
                            || !recentCategories.contains(item.category()))
                    .toList();
            if (!categoryFiltered.isEmpty()) {
                eligible = new ArrayList<>(categoryFiltered);
            }
        }
        if (eligible.isEmpty()) {
            for (PlaybackItem item : playlist.items()) {
                if (item.enabled() && item.conditions().matches(manager, screenId)
                        && state.cooldownUntilMillis(item.key()) <= now) {
                    eligible.add(item);
                }
            }
        }
        if (eligible.size() > 1) {
            eligible.removeIf(item -> item.key().equals(state.currentItem));
        }
        PlaybackItem overdue = eligible.stream()
                .filter(item -> item.guaranteedAfterMillis() > 0)
                .filter(item -> now - state.lastPlayedMillis.getOrDefault(
                        item.key(), state.createdAtMillis) >= item.guaranteedAfterMillis())
                .max(java.util.Comparator.comparingLong(item -> now
                        - state.lastPlayedMillis.getOrDefault(
                        item.key(), state.createdAtMillis)))
                .orElse(null);
        if (overdue != null) {
            return overdue;
        }
        long totalWeight = 0;
        for (PlaybackItem item : eligible) {
            totalWeight += item.weight();
        }
        if (totalWeight < 1) {
            return null;
        }
        long roll = random.nextLong(totalWeight);
        for (PlaybackItem item : eligible) {
            roll -= item.weight();
            if (roll < 0) {
                return item;
            }
        }
        return eligible.getLast();
    }

    private boolean playItem(String screenId, PlaybackItem item, RuntimeState state, long now) {
        Optional<ResolvedPlayback> resolved = item.resolve(random);
        if (resolved.isEmpty()) {
            return false;
        }
        ResolvedPlayback playback = resolved.get();
        boolean switched = switch (item.type()) {
            case "wait", "wait-viewers", "wait-stream", "branch" -> true;
            case "manual", "wait-manual" -> {
                state.paused = true;
                yield true;
            }
            case "command" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), playback.message());
            case "broadcast" -> {
                Bukkit.broadcast(net.kyori.adventure.text.Component.text(playback.message()));
                yield true;
            }
            case "sound" -> {
                for (var player : Bukkit.getOnlinePlayers()) {
                    player.playSound(player.getLocation(), playback.message(), 1.0f, 1.0f);
                }
                yield true;
            }
            case "title" -> {
                net.kyori.adventure.title.Title title =
                        net.kyori.adventure.title.Title.title(
                                net.kyori.adventure.text.Component.text(playback.message()),
                                net.kyori.adventure.text.Component.empty());
                Bukkit.getOnlinePlayers().forEach(player -> player.showTitle(title));
                yield true;
            }
            case "group" -> manager.applyPlaybackGroup(item.target(), playback.message(), item.actionValue()) > 0;
            default -> playback.source() == null
                    ? manager.showRuntimeMessage(screenId, playback.message())
                    : manager.switchRuntimeSource(screenId, playback.source());
        };
        if (!switched) {
            return false;
        }
        state.currentItem = item.key();
        state.currentLabel = item.id();
        state.currentSource = playback.source();
        state.currentDurationMillis = playback.durationMillis();
        state.nextSwitchMillis = now + playback.durationMillis();
        state.reason = state.activeEvent == null
                ? reason("playlist-selected", "playlist", item.ownerId(), "weight", item.weight())
                : reason("event-selected", "event", state.activeEvent.eventId);
        state.addHistory((state.activeEvent == null ? "PLAYLIST " : "EVENT ") + item.id() + " - " + state.reason);
        state.played(item, now);
        if (item.cooldownMillis() > 0) {
            state.cooldowns.put(item.key(), now + item.cooldownMillis());
        }
        return true;
    }

    private Map<String, Playlist> readPlaylists() {
        Map<String, Playlist> result = new LinkedHashMap<>();
        org.bukkit.configuration.ConfigurationSection root = manager.config().getConfigurationSection("playlists");
        if (root == null) {
            return result;
        }
        for (String rawId : root.getKeys(false)) {
            String id = ScreenDefinition.normalizeId(rawId);
            org.bukkit.configuration.ConfigurationSection section = root.getConfigurationSection(rawId);
            if (!ScreenDefinition.isValidId(id) || section == null) {
                continue;
            }
            List<PlaybackItem> items = readItems(id, section, "items");
            result.put(id, new Playlist(id, items,
                    Math.max(0, section.getInt("history-window", 1)),
                    Math.max(0, section.getInt("category-history-window", 1))));
        }
        return result;
    }

    private Map<String, EventDefinition> readEvents() {
        Map<String, EventDefinition> result = new LinkedHashMap<>();
        org.bukkit.configuration.ConfigurationSection root = manager.config().getConfigurationSection("events");
        if (root == null) {
            return result;
        }
        for (String rawId : root.getKeys(false)) {
            String id = ScreenDefinition.normalizeId(rawId);
            org.bukkit.configuration.ConfigurationSection section = root.getConfigurationSection(rawId);
            if (!ScreenDefinition.isValidId(id) || section == null) {
                continue;
            }
            List<PlaybackItem> items = readItems(id, section, "items");
            result.put(id, new EventDefinition(id, section.getInt("priority", 0), items));
        }
        return result;
    }

    private List<PlaybackItem> readItems(String ownerId, org.bukkit.configuration.ConfigurationSection section, String childName) {
        List<PlaybackItem> items = new ArrayList<>();
        org.bukkit.configuration.ConfigurationSection itemRoot = section.getConfigurationSection(childName);
        if (itemRoot == null) {
            return items;
        }
        long defaultDuration = DurationParser.parseMillis(
                section.get("default-duration"),
                DurationParser.parseMillis(
                        manager.config().get("playback.default-duration"), 30_000));
        for (String rawItemId : itemRoot.getKeys(false)) {
            org.bukkit.configuration.ConfigurationSection itemSection = itemRoot.getConfigurationSection(rawItemId);
            if (itemSection == null) {
                continue;
            }
            PlaybackItem item = PlaybackItem.fromSection(ownerId, rawItemId, itemSection, defaultDuration);
            if (item != null) {
                items.add(item);
            }
        }
        return List.copyOf(items);
    }

    private String reason(String key, Object... placeholders) {
        return manager.messages().plain("studio.reason." + key, placeholders);
    }

    private static final class EventPlayback {
        private final String eventId;
        private int index;

        private EventPlayback(String eventId) {
            this.eventId = eventId;
        }
    }

    private static final class RuntimeState {
        private final Map<String, Long> cooldowns = new HashMap<>();
        private final Deque<QueuedPlayback> queue = new ArrayDeque<>();
        private final Deque<String> history = new ArrayDeque<>();
        private final Deque<String> recentItemKeys = new ArrayDeque<>();
        private final Deque<String> recentCategories = new ArrayDeque<>();
        private final Map<String, Long> lastPlayedMillis = new HashMap<>();
        private final long createdAtMillis = System.currentTimeMillis();
        private EventPlayback activeEvent;
        private String currentItem = "";
        private String currentLabel = "";
        private String reason = "";
        private ScreenSource currentSource;
        private long currentDurationMillis = 30_000;
        private long nextSwitchMillis;
        private boolean paused;
        private boolean repeat;

        private long cooldownUntilMillis(String itemKey) {
            return cooldowns.getOrDefault(itemKey, 0L);
        }

        private String currentItemLabel() {
            return currentLabel == null || currentLabel.isBlank() ? "none" : currentLabel;
        }

        private String nextLabel() {
            QueuedPlayback queued = queue.peekFirst();
            return queued == null ? "automatic selection" : queued.label();
        }

        private void addHistory(String value) {
            history.addFirst(System.currentTimeMillis() + " " + value);
            while (history.size() > 20) {
                history.removeLast();
            }
            if (currentItem != null && !currentItem.isBlank()) {
                recentItemKeys.addFirst(currentItem);
                while (recentItemKeys.size() > 20) {
                    recentItemKeys.removeLast();
                }
            }
        }

        private void played(PlaybackItem item, long now) {
            lastPlayedMillis.put(item.key(), now);
            if (item.category() != null && !item.category().isBlank()) {
                recentCategories.addFirst(item.category());
                while (recentCategories.size() > 20) {
                    recentCategories.removeLast();
                }
            }
        }

        private List<String> recentKeys(int count) {
            return recentItemKeys.stream().limit(count).toList();
        }
    }

    private record QueuedPlayback(ScreenSource source, String label, long durationMillis) {
    }
}
