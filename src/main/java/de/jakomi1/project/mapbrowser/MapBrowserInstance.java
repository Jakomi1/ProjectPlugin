package de.jakomi1.project.mapbrowser;

/**
 * Internal handle to a single map browser instance which is rendered off screen.
 * <p>
 * The handle is provided by a {@link MapBrowserEngine} implementation which
 * abstracts the underlying browser technology (e.g. JCEF) away from the manager.
 */
public interface MapBrowserInstance {

    String url();

    int pixelWidth();

    int pixelHeight();

    boolean alive();
}
