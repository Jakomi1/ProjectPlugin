package de.jakomi1.project.sound;

import de.maxhenkel.voicechat.api.Position;
import de.maxhenkel.voicechat.api.ServerLevel;
import de.maxhenkel.voicechat.api.VolumeCategory;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.AudioPlayer;
import de.maxhenkel.voicechat.api.audiochannel.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.audiosender.AudioSender;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import org.bukkit.World;
import org.bukkit.util.BlockVector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link SoundBridge} implementation backed by the Simple Voice Chat API.
 * <p>
 * Screen audio uses one locational audio channel plus one audio player per screen.
 * The player continuously pulls 960 sample frames from a small queue; silence is
 * emitted while the queue is empty so that the channel can be reused without
 * restarting the encoder. Browser audio uses the per-player audio sender.
 */
public final class SimpleVoiceChatSoundBridge implements SoundBridge {

    /** Volume category id: only lowercase letters and underscores, at most 16 chars. */
    private static final String CATEGORY_ID = "screen_audio";

    /** Simple Voice Chat plays mono 20ms frames at 48kHz, which is 960 samples. */
    private static final int FRAME_SAMPLES = 960;

    private final VoicechatServerApi api;
    private final VolumeCategory category;
    private final Map<UUID, ScreenStream> screens = new ConcurrentHashMap<>();
    private final Map<UUID, Long> failedScreens = new ConcurrentHashMap<>();
    private final Map<UUID, AudioSender> browserSenders = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicBoolean closed = new AtomicBoolean();

    public SimpleVoiceChatSoundBridge(VoicechatServerApi api) {
        this.api = api;
        this.category = createCategory();
        registerCategory();
    }

    private VolumeCategory createCategory() {
        if (api == null) {
            return null;
        }
        try {
            return api.volumeCategoryBuilder()
                    .setId(CATEGORY_ID)
                    .setName("Screen & Browser Audio")
                    .setDescription("Audio played by world screens and map browsers")
                    .build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void registerCategory() {
        if (api == null || category == null) {
            return;
        }
        try {
            api.registerVolumeCategory(category);
        } catch (Throwable ignored) {
            // already registered by a previous instance - that is fine
        }
    }

    @Override
    public boolean playScreenAudio(UUID screenId, World world, BlockVector location, double distance, short[] pcmAudio) {
        if (location == null) {
            return false;
        }
        return playScreenAudio(screenId, world,
                location.getBlockX() + 0.5D,
                location.getBlockY() + 0.5D,
                location.getBlockZ() + 0.5D,
                distance, pcmAudio);
    }

    @Override
    public boolean playScreenAudio(UUID screenId, World world, double x, double y, double z,
                                    double distance, short[] pcmAudio) {
        if (closed.get() || api == null || screenId == null || world == null) {
            return false;
        }

        ScreenStream stream = screens.get(screenId);

        if (stream == null) {
            long now = System.currentTimeMillis();
            Long failedAt = failedScreens.get(screenId);
            if (failedAt != null && (now - failedAt) < 5000L) {
                return false; // avoid spamming failed stream creation every frame
            }

            stream = createStream(screenId, world, x, y, z, distance);
            if (stream == null) {
                failedScreens.put(screenId, now);
                org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] Could not create voice chat stream for screen "
                        + screenId + " at " + world.getName() + " " + x + "," + y + "," + z);
                return false;
            }
            failedScreens.remove(screenId);
            screens.put(screenId, stream);
            org.bukkit.Bukkit.getLogger().info("[ScreenAudio] Voice chat stream created for screen " + screenId
                    + " at " + world.getName() + " " + String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z)
                    + " distance=" + distance);
        } else {
            try {
                Position position = api.createPosition(x, y, z);
                stream.updateLocation(position, (float) Math.max(1.0D, distance));
            } catch (Throwable ignored) {
                // keep streaming audio even if position update fails
            }
        }

        if (pcmAudio != null) {
            stream.offer(pcmAudio);
        }

        return true;
    }

    private ScreenStream createStream(UUID screenId, World world, double x, double y, double z, double distance) {
        try {
            ServerLevel level = api.fromServerLevel(world);
            if (level == null) {
                org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] fromServerLevel returned null for world " + world.getName());
                return null;
            }

            Position position = api.createPosition(x, y, z);

            LocationalAudioChannel channel = api.createLocationalAudioChannel(screenId, level, position);
            if (channel == null) {
                org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] createLocationalAudioChannel returned null");
                return null;
            }

            try {
                channel.setCategory(CATEGORY_ID);
            } catch (Throwable ignored) {
                // categories are optional
            }
            try {
                channel.setDistance((float) Math.max(1.0D, distance));
            } catch (Throwable ignored) {
                // distance is optional
            }

            OpusEncoder encoder = api.createEncoder();
            if (encoder == null) {
                org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] createEncoder returned null");
                return null;
            }

            ScreenStream stream = new ScreenStream(channel, encoder);
            AudioPlayer player = api.createAudioPlayer(channel, encoder, stream::nextFrame);
            if (player == null) {
                encoder.close();
                org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] createAudioPlayer returned null");
                return null;
            }

            stream.player = player;
            player.startPlaying();
            return stream;
        } catch (Throwable throwable) {
            org.bukkit.Bukkit.getLogger().warning("[ScreenAudio] Failed to create stream: "
                    + throwable.getClass().getName() + ": " + throwable.getMessage());
            return null;
        }
    }

    @Override
    public boolean playBrowserAudio(UUID playerId, byte[] opusAudio) {
        if (closed.get() || api == null || playerId == null || opusAudio == null || opusAudio.length == 0) {
            return false;
        }

        AudioSender sender = browserSenders.get(playerId);
        if (sender == null) {
            sender = createBrowserSender(playerId);
            if (sender == null) {
                return false;
            }
            AudioSender previous = browserSenders.putIfAbsent(playerId, sender);
            if (previous != null) {
                unregisterBrowserSender(playerId, sender);
                sender = previous;
            }
        }

        try {
            sender.whispering(true);
            sender.sequenceNumber(sequence.incrementAndGet());

            if (!sender.canSend()) {
                return false;
            }

            return sender.send(opusAudio);
        } catch (Throwable ignored) {
            // The sender became invalid (for example the player disconnected).
            unregisterBrowserSender(playerId, sender);
            return false;
        }
    }

    private AudioSender createBrowserSender(UUID playerId) {
        try {
            VoicechatConnection connection = api.getConnectionOf(playerId);
            if (connection == null) {
                return null;
            }

            AudioSender sender = api.createAudioSender(connection);
            if (sender == null || !api.registerAudioSender(sender)) {
                return null;
            }

            return sender;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void unregisterBrowserSender(UUID playerId, AudioSender sender) {
        if (sender == null) {
            return;
        }
        browserSenders.remove(playerId, sender);
        try {
            sender.reset();
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            if (api != null) {
                api.unregisterAudioSender(sender);
            }
        } catch (Throwable ignored) {
            // ignore
        }
    }

    @Override
    public boolean stopScreenAudio(UUID screenId) {
        if (screenId == null) {
            return false;
        }
        failedScreens.remove(screenId);
        ScreenStream stream = screens.remove(screenId);
        if (stream != null) {
            stream.stop();
        }
        return true;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        for (ScreenStream stream : screens.values()) {
            stream.stop();
        }
        screens.clear();

        for (Map.Entry<UUID, AudioSender> entry : browserSenders.entrySet()) {
            unregisterBrowserSender(entry.getKey(), entry.getValue());
        }
        browserSenders.clear();

        if (api != null && category != null) {
            try {
                api.unregisterVolumeCategory(category);
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }

    private static short[] normalize(short[] frame) {
        if (frame == null) {
            return null;
        }
        if (frame.length == FRAME_SAMPLES) {
            return frame;
        }

        short[] normalized = new short[FRAME_SAMPLES];
        System.arraycopy(frame, 0, normalized, 0, Math.min(frame.length, FRAME_SAMPLES));
        return normalized;
    }

    /**
     * One screen channel with a bounded frame queue and a continuous player thread.
     */
    private static final class ScreenStream {

        private static final short[] SILENCE = new short[FRAME_SAMPLES];

        private final LocationalAudioChannel channel;
        private final OpusEncoder encoder;
        private final ConcurrentLinkedQueue<short[]> frames = new ConcurrentLinkedQueue<>();
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final AtomicBoolean loggedFirstFrame = new AtomicBoolean(false);
        private volatile AudioPlayer player;

        private ScreenStream(LocationalAudioChannel channel, OpusEncoder encoder) {
            this.channel = channel;
            this.encoder = encoder;
        }

        private void offer(short[] frame) {
            short[] normalized = normalize(frame);
            if (normalized == null) {
                return;
            }

            // Keep the queue bounded so a slow consumer never grows without limit.
            while (frames.size() >= 32) {
                frames.poll();
            }
            frames.offer(normalized);
            if (loggedFirstFrame.compareAndSet(false, true)) {
                org.bukkit.Bukkit.getLogger().info("[ScreenAudio] First audio frame queued for screen channel.");
            }
        }

        private void updateLocation(Position position, float distance) {
            try {
                channel.updateLocation(position);
                channel.setDistance(distance);
            } catch (Throwable ignored) {
                // ignore optional locational updates
            }
        }

        private short[] nextFrame() {
            if (!running.get()) {
                return null;
            }

            short[] frame = frames.poll();
            return frame == null ? SILENCE : frame;
        }

        private void stop() {
            running.set(false);
            frames.clear();

            AudioPlayer current = player;
            if (current != null) {
                try {
                    current.stopPlaying();
                } catch (Throwable ignored) {
                    // ignore
                }
            }

            try {
                channel.flush();
            } catch (Throwable ignored) {
                // ignore
            }
        }
    }
}
