package de.jakomi1.project.screen;

import org.bukkit.Bukkit;

/**
 * Central switch for the verbose screen debug output.
 * <p>
 * Warnings and errors are always printed. Periodic status lines (frame counts,
 * spawn state, view counts) are only printed while this flag is enabled, which
 * keeps the console quiet by default.
 */
public final class ScreenDebug {

    private static volatile boolean enabled;

    private ScreenDebug() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void enabled(boolean value) {
        enabled = value;
    }

    public static void info(String message) {
        if (enabled) {
            Bukkit.getLogger().info(message);
        }
    }
}
