package de.jakomi1.project.screen;

import org.bukkit.Bukkit;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Conditions which control when a playback item may run.
 */
public record PlaybackConditions(
        int minOnline,
        int maxOnline,
        int minViewers,
        int maxViewers,
        String viewerPermission,
        String allViewersPermission,
        double tpsAbove,
        double tpsBelow,
        String world,
        List<DayOfWeek> days
) {

    public String describe() {
        List<String> values = new ArrayList<>();
        if (minOnline > 0) values.add("online >= " + minOnline);
        if (maxOnline > 0) values.add("online <= " + maxOnline);
        if (minViewers > 0) values.add("viewers >= " + minViewers);
        if (maxViewers > 0) values.add("viewers <= " + maxViewers);
        if (viewerPermission != null && !viewerPermission.isBlank()) {
            values.add("a viewer has " + viewerPermission);
        }
        if (allViewersPermission != null && !allViewersPermission.isBlank()) {
            values.add("all viewers have " + allViewersPermission);
        }
        if (tpsAbove > 0) values.add("TPS > " + tpsAbove);
        if (tpsBelow > 0) values.add("TPS < " + tpsBelow);
        if (world != null && !world.isBlank()) values.add("world = " + world);
        if (days != null && !days.isEmpty()) values.add("day in " + days);
        return values.isEmpty() ? "always" : String.join(" AND ", values);
    }

    public List<String> failures(LuigiScreenManager manager, String screenId) {
        List<String> result = new ArrayList<>();
        int online = Bukkit.getOnlinePlayers().size();
        int viewers = manager.screenViewerCount(screenId);
        double tps = Bukkit.getTPS()[0];

        if (minOnline > 0 && online < minOnline) {
            result.add("online players " + online + " < " + minOnline);
        }
        if (maxOnline > 0 && online > maxOnline) {
            result.add("online players " + online + " > " + maxOnline);
        }
        if (minViewers > 0 && viewers < minViewers) {
            result.add("viewers " + viewers + " < " + minViewers);
        }
        if (maxViewers > 0 && viewers > maxViewers) {
            result.add("viewers " + viewers + " > " + maxViewers);
        }
        if (viewerPermission != null && !viewerPermission.isBlank()
                && !manager.screenHasViewerWithPermission(screenId, viewerPermission)) {
            result.add("no nearby viewer has " + viewerPermission);
        }
        if (allViewersPermission != null && !allViewersPermission.isBlank()
                && !manager.allScreenViewersHavePermission(screenId, allViewersPermission)) {
            result.add("not every nearby viewer has " + allViewersPermission);
        }
        if (tpsAbove > 0 && tps < tpsAbove) {
            result.add("TPS " + String.format(java.util.Locale.ROOT, "%.2f", tps) + " < " + tpsAbove);
        }
        if (tpsBelow > 0 && tps > tpsBelow) {
            result.add("TPS " + String.format(java.util.Locale.ROOT, "%.2f", tps) + " > " + tpsBelow);
        }
        String screenWorld = manager.screenDefinition(screenId) == null
                ? null
                : manager.screenDefinition(screenId).world();
        if (world != null && !world.isBlank()
                && (screenWorld == null || !screenWorld.equalsIgnoreCase(world))) {
            result.add("screen world is not " + world);
        }
        if (days != null && !days.isEmpty()
                && !days.contains(LocalDateTime.now().getDayOfWeek())) {
            result.add("today is not in " + days);
        }
        return result;
    }

    public boolean matches(LuigiScreenManager manager, String screenId) {
        return failures(manager, screenId).isEmpty();
    }

    public static PlaybackConditions from(org.bukkit.configuration.ConfigurationSection item) {
        org.bukkit.configuration.ConfigurationSection conditions = item.getConfigurationSection("conditions");
        return new PlaybackConditions(
                getInt(item, conditions, "min-online", 0),
                getInt(item, conditions, "max-online", 0),
                getInt(item, conditions, "min-viewers", 0),
                getInt(item, conditions, "max-viewers", 0),
                getString(item, conditions, "viewer-permission", ""),
                getString(item, conditions, "all-viewers-permission", ""),
                getDouble(item, conditions, "tps-above", 0),
                getDouble(item, conditions, "tps-below", 0),
                getString(item, conditions, "world", ""),
                readDays(item, conditions)
        );
    }

    private static List<DayOfWeek> readDays(
            org.bukkit.configuration.ConfigurationSection item,
            org.bukkit.configuration.ConfigurationSection conditions) {
        List<String> values = conditions != null && conditions.contains("days")
                ? conditions.getStringList("days")
                : item.getStringList("days");
        List<DayOfWeek> result = new ArrayList<>();
        for (String value : values) {
            try {
                result.add(DayOfWeek.valueOf(value.toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return List.copyOf(result);
    }

    private static int getInt(
            org.bukkit.configuration.ConfigurationSection item,
            org.bukkit.configuration.ConfigurationSection conditions,
            String key,
            int fallback) {
        if (conditions != null && conditions.contains(key)) {
            return conditions.getInt(key, fallback);
        }
        return item.getInt(key, fallback);
    }

    private static double getDouble(
            org.bukkit.configuration.ConfigurationSection item,
            org.bukkit.configuration.ConfigurationSection conditions,
            String key,
            double fallback) {
        if (conditions != null && conditions.contains(key)) {
            return conditions.getDouble(key, fallback);
        }
        return item.getDouble(key, fallback);
    }

    private static String getString(
            org.bukkit.configuration.ConfigurationSection item,
            org.bukkit.configuration.ConfigurationSection conditions,
            String key,
            String fallback) {
        if (conditions != null && conditions.contains(key)) {
            return conditions.getString(key, fallback);
        }
        return item.getString(key, fallback);
    }
}
