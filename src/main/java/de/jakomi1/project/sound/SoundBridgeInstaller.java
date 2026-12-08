package de.jakomi1.project.sound;

/**
 * Small, voice-chat free handle to an installed sound bridge.
 * <p>
 * The concrete installer lives in classes which reference the Simple Voice Chat
 * API. Keeping this interface free of those types allows the plugin to be started
 * without Simple Voice Chat being installed.
 */
public interface SoundBridgeInstaller {

    /**
     * @return the installed bridge, or {@code null} if voice chat is not available
     */
    SoundBridge bridge();

    /**
     * Unregisters the bridge from Simple Voice Chat.
     */
    void close();
}
