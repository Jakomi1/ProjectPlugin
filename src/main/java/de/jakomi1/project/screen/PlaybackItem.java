package de.jakomi1.project.screen;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * A single playback item of a playlist or an event sequence.
 * <p>
 * Items can either play a source, play a local folder of media or trigger
 * scripted actions (text, command, broadcast, sound, title, group, branch, ...).
 */
public record PlaybackItem(
        String ownerId,
        String id,
        String type,
        ScreenSource source,
        String folder,
        List<SourceType> mediaTypes,
        List<ScreenSource> folderSources,
        String message,
        String actionValue,
        String target,
        String category,
        long guaranteedAfterMillis,
        int weight,
        long durationMillis,
        long cooldownMillis,
        boolean enabled,
        PlaybackConditions conditions
) {

    public String key() {
        return ownerId + ":" + id;
    }

    public PlaybackItemView view(long totalWeight) {
        String value = source != null ? source.displayValue()
                : folder != null ? folder : message;
        double probability = totalWeight < 1 ? 0 : weight * 100.0 / totalWeight;
        return new PlaybackItemView(id, type, value, weight, probability,
                durationMillis, cooldownMillis, enabled, conditions.describe());
    }

    public Optional<ResolvedPlayback> resolve(Random random) {
        if (source != null) {
            return Optional.of(new ResolvedPlayback(source, null, durationMillis));
        }
        if (folder != null && !folder.isBlank()) {
            if (folderSources.isEmpty()) {
                return Optional.empty();
            }
            ScreenSource chosen = folderSources.get(random.nextInt(folderSources.size()));
            return Optional.of(new ResolvedPlayback(chosen, null, durationMillis));
        }
        if ("text".equals(type) || "countdown".equals(type)) {
            return Optional.of(new ResolvedPlayback(null, message, durationMillis));
        }
        if (List.of("wait", "manual", "wait-manual", "wait-viewers",
                "wait-stream", "command", "broadcast", "sound", "title",
                "group", "branch").contains(type)) {
            return Optional.of(new ResolvedPlayback(null, message, durationMillis));
        }
        return Optional.empty();
    }

    public static PlaybackItem fromSection(
            String ownerId, String rawId, ConfigurationSection section, long defaultDuration) {
        String id = ScreenDefinition.normalizeId(section.getString("id", rawId));
        if (!ScreenDefinition.isValidId(id)) {
            return null;
        }
        String type = section.getString("type", "image")
                .trim()
                .toLowerCase(java.util.Locale.ROOT)
                .replace('_', '-');
        int weight = Math.max(1, section.getInt("weight", 1));
        boolean enabled = section.getBoolean("enabled", true);
        long duration = Math.max(1_000,
                DurationParser.parseMillis(section.get("duration"), defaultDuration));
        long cooldown = DurationParser.parseMillis(section.get("cooldown"), 0);
        PlaybackConditions conditions = PlaybackConditions.from(section);

        if ("folder".equals(type)) {
            String folder = section.getString("folder", section.getString("value", ""));
            return new PlaybackItem(ownerId, id, type, null, folder,
                    readMediaTypes(section), List.of(), "", "", "",
                    section.getString("category", ""),
                    DurationParser.parseMillis(section.get("guaranteed-after"), 0),
                    weight, duration, cooldown, enabled, conditions);
        }
        if ("text".equals(type) || "countdown".equals(type)) {
            String text = section.getString("text",
                    section.getString("title", type.equals("countdown") ? "Starting soon" : id));
            return new PlaybackItem(ownerId, id, type, null, null, List.of(), List.of(),
                    text, "", "", section.getString("category", ""),
                    DurationParser.parseMillis(section.get("guaranteed-after"), 0),
                    weight, duration, cooldown, enabled, conditions);
        }
        if (List.of("wait", "manual", "wait-manual", "wait-viewers",
                "wait-stream", "command", "broadcast", "sound", "title",
                "group", "branch").contains(type)) {
            String action = switch (type) {
                case "command" -> section.getString("command", "");
                case "sound" -> section.getString("sound", "block.note_block.pling");
                case "group" -> section.getString("action", "return");
                default -> section.getString("text",
                        section.getString("message", id));
            };
            String target = "branch".equals(type)
                    ? section.getString("then-event", "")
                    : section.getString("target", "");
            String actionValue = "branch".equals(type)
                    ? section.getString("else-event", "")
                    : section.getString("value", "");
            return new PlaybackItem(ownerId, id, type, null, null, List.of(), List.of(),
                    action, ScreenDefinition.normalizeId(actionValue),
                    ScreenDefinition.normalizeId(target),
                    section.getString("category", ""),
                    DurationParser.parseMillis(section.get("guaranteed-after"), 0),
                    weight, duration, cooldown, enabled, conditions);
        }
        SourceType sourceType = SourceType.parse(type);
        String value = section.getString("value", section.getString("url", ""));
        ScreenSource source = sourceType == null ? null : new ScreenSource(sourceType, value);
        if (source == null || !source.isValid()) {
            return null;
        }
        return new PlaybackItem(ownerId, id, type, source, null, List.of(), List.of(),
                "", "", "", section.getString("category", ""),
                DurationParser.parseMillis(section.get("guaranteed-after"), 0),
                weight, duration, cooldown, enabled, conditions);
    }

    private static List<SourceType> readMediaTypes(ConfigurationSection section) {
        List<String> configured = section.getStringList("media-types");
        if (configured.isEmpty()) {
            return List.of(SourceType.VIDEO, SourceType.IMAGE, SourceType.GIF);
        }
        List<SourceType> result = new java.util.ArrayList<>();
        for (String value : configured) {
            SourceType type = SourceType.parse(value);
            if (type == SourceType.VIDEO || type == SourceType.IMAGE || type == SourceType.GIF) {
                result.add(type);
            }
        }
        return result.isEmpty()
                ? List.of(SourceType.VIDEO, SourceType.IMAGE, SourceType.GIF)
                : List.copyOf(result);
    }

    private record ResolvedPlayback(
            ScreenSource source,
            String message,
            long durationMillis
    ) {
    }
}
