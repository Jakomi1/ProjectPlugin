package de.jakomi1.project.screen;

import java.util.UUID;

/**
 * Abstraction of the rendering backend which turns frames into visible screen content.
 */
public interface ScreenEngine {

    ScreenDisplay create(ScreenDefinition definition);

    void renderFrame(ScreenDisplay display, int[] pixels, int width, int height);

    void spawn(ScreenDisplay display, UUID viewer);

    void despawn(ScreenDisplay display, UUID viewer);

    void resize(ScreenDisplay display, ScreenDefinition definition);

    void dispose(ScreenDisplay display);
}
