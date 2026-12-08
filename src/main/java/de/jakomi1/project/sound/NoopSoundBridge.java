package de.jakomi1.project.sound;

import org.bukkit.World;
import org.bukkit.util.BlockVector;

import java.util.UUID;

/**
 * Bridge used when Simple Voice Chat is not installed. It silently accepts every
 * call so that callers do not need to null-check the bridge.
 */
public enum NoopSoundBridge implements SoundBridge {

    INSTANCE;

    @Override
    public boolean playScreenAudio(UUID screenId, World world, BlockVector location, double distance, short[] pcmAudio) {
        return false;
    }

    @Override
    public boolean playBrowserAudio(UUID playerId, byte[] opusAudio) {
        return false;
    }

    @Override
    public boolean stopScreenAudio(UUID screenId) {
        return false;
    }
}
