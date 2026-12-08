package de.jakomi1.project.screen;

import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Abstraction of the rendering backend which turns frames into visible screen content.
 */
public interface ScreenEngine {

    ScreenDisplay create(ScreenDefinition definition);

    void renderFrame(ScreenDisplay display, int[] pixels, int width, int height, UUID viewer);

    void spawn(ScreenDisplay display, UUID viewer);

    void despawn(ScreenDisplay display, UUID viewer);

    void resize(ScreenDisplay display, int width, int height);

    void dispose(ScreenDisplay display);
}
