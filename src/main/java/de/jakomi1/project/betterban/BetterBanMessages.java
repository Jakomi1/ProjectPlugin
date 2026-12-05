package de.jakomi1.project.betterban;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public final class BetterBanMessages {

    private final Component prefix;

    public BetterBanMessages(Component prefix) {
        this.prefix = prefix == null ? Component.empty() : prefix;
    }

    public Component prefix() {
        return prefix;
    }

    public Component info(String text) {
        return prefix.append(Component.text(text == null ? "" : text, NamedTextColor.GRAY));
    }

    public Component success(String text) {
        return prefix.append(Component.text(text == null ? "" : text, NamedTextColor.YELLOW));
    }

    public Component error(String text) {
        return prefix.append(Component.text(text == null ? "" : text, NamedTextColor.RED));
    }

    public Component plain(String text, NamedTextColor color) {
        return Component.text(text == null ? "" : text, color == null ? NamedTextColor.GRAY : color);
    }

    public Component banMessage(BanEntry entry) {
        if (entry == null) {
            return error("Du bist nicht gebannt.");
        }

        Component message = entry.permanent()
                ? error("Du wurdest permanent gebannt.")
                : error("Du wurdest fuer " + BetterBanTime.formatDuration(remaining(entry)) + " gebannt.");

        return appendReason(message, entry.reason());
    }

    public Component chatBanMessage(BanEntry entry) {
        if (entry == null) {
            return error("Du bist nicht aus dem Chat gebannt.");
        }

        Component message = entry.permanent()
                ? error("Du wurdest permanent aus dem Chat gebannt.")
                : error("Du wurdest fuer " + BetterBanTime.formatDuration(remaining(entry)) + " aus dem Chat gebannt.");

        return appendReason(message, entry.reason());
    }

    public Component voiceBanMessage(BanEntry entry) {
        if (entry == null) {
            return error("Du bist nicht aus dem Voicechat gebannt.");
        }

        Component message = entry.permanent()
                ? error("Du wurdest permanent aus dem Voicechat gebannt.")
                : error("Du wurdest fuer " + BetterBanTime.formatDuration(remaining(entry)) + " aus dem Voicechat gebannt.");

        return appendReason(message, entry.reason());
    }

    public Component kickMessage(String reason) {
        Component message = error("Du wurdest vom Server gekickt.");
        return appendReason(message, reason);
    }

    private Component appendReason(Component message, String reason) {
        if (reason == null || reason.isBlank()) {
            return message;
        }

        return message.append(Component.newline())
                .append(Component.text("Grund: " + reason, NamedTextColor.GRAY));
    }

    private static long remaining(BanEntry entry) {
        if (entry.permanent()) {
            return 0L;
        }

        return Math.max(entry.endTimestamp() - System.currentTimeMillis(), 0L);
    }
}
