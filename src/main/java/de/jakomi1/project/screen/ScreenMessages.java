package de.jakomi1.project.screen;

import net.kyori.adventure.text.Component;

/**
 * Message provider for screen related texts (keys + placeholders).
 */
public interface ScreenMessages {

    String plain(String key, Object... placeholders);

    Component component(String key, Object... placeholders);
}
