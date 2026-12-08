package de.jakomi1.project.mapbrowser;

import org.bukkit.entity.Player;

/**
 * Abstraction of the map browser backend used by the {@link MapBrowserManager}.
 * <p>
 * Implementations wrap the actual browser technology (for example the JCEF based
 * browser of the MapBrowser plugin) and can be provided by other plugins, which
 * makes the manager fully pluggable.
 */
public interface MapBrowserEngine {

    MapBrowserInstance create(String url, int width, int height);

    void loadUrl(MapBrowserInstance instance, String url);

    int[] pixelData(MapBrowserInstance instance);

    int pixelWidth(MapBrowserInstance instance);

    int pixelHeight(MapBrowserInstance instance);

    void executeJavaScript(MapBrowserInstance instance, String script);

    void handleKey(MapBrowserInstance instance, int keyCode, String action);

    void sendInput(MapBrowserInstance instance, String text);

    void resize(MapBrowserInstance instance, int width, int height);

    void reload(MapBrowserInstance instance);

    void dispose(MapBrowserInstance instance);

    void renderFrame(MapBrowserInstance instance, int[] pixels, int width, int height, Player viewer);
}
