package de.jakomi1.project.sound;

import org.bukkit.World;
import org.bukkit.util.BlockVector;

import java.util.UUID;

/**
 * Transport used by the display libraries to hand audio to Simple Voice Chat.
 * <p>
 * The two display concepts of the plugin (world screens and map browsers) capture
 * their audio independently, but both end up here. Screen audio is spatial and is
 * played through a locational voice chat channel, while browser audio is sent
 * directly to the listening player.
 * <p>
 * Implementations must be safe to call from any thread and must never throw. A
 * bridge that is not available simply returns {@code false}.
 */
public interface SoundBridge {

    /**
     * Starts (or feeds) the spatial audio stream of a screen.
     *
     * @param screenId stable id of the screen
     * @param world    world of the screen
     * @param location block location of the screen
     * @param distance hearing distance in blocks
     * @param pcmAudio mono 48 kHz 16 bit PCM frame, or {@code null} to only make sure
     *                 that the stream is alive
     * @return {@code true} if the frame was accepted
     */
    boolean playScreenAudio(UUID screenId, World world, BlockVector location, double distance, short[] pcmAudio);

    /**
     * Sends opus encoded browser audio to a single player.
     *
     * @param playerId unique id of the listening player
     * @param opusAudio opus encoded audio data
     * @return {@code true} if the data was handed over successfully
     */
    boolean playBrowserAudio(UUID playerId, byte[] opusAudio);

    /**
     * Stops the spatial audio stream of a screen and releases its channel.
     */
    boolean stopScreenAudio(UUID screenId);

    /**
     * Releases all resources of the bridge. Called when the plugin shuts down.
     */
    default void close() {
    }
}
