package de.jakomi1.project.sound;

import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;

import java.util.function.Consumer;

/**
 * Simple Voice Chat plugin which installs the {@link SimpleVoiceChatSoundBridge}.
 * <p>
 * The plugin is registered through the {@code BukkitVoicechatService}. When voice
 * chat initializes the plugin, the server api is used to build the bridge and the
 * optional listener is notified so that the display managers can pick it up.
 */
public final class SimpleVoiceChatPlugin implements VoicechatPlugin, SoundBridgeInstaller {

    private final Consumer<SoundBridge> listener;

    private volatile VoicechatApi api;
    private volatile SoundBridge bridge;

    public SimpleVoiceChatPlugin() {
        this(null);
    }

    public SimpleVoiceChatPlugin(Consumer<SoundBridge> listener) {
        this.listener = listener;
    }

    @Override
    public String getPluginId() {
        return "projectplugin_display_audio";
    }

    @Override
    public void initialize(VoicechatApi api) {
        this.api = api;

        if (!(api instanceof VoicechatServerApi serverApi)) {
            return;
        }

        SimpleVoiceChatSoundBridge created = new SimpleVoiceChatSoundBridge(serverApi);
        this.bridge = created;

        Consumer<SoundBridge> consumer = listener;
        if (consumer != null) {
            try {
                consumer.accept(created);
            } catch (Throwable ignored) {
                // a broken listener must not break voice chat
            }
        }
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        // The display bridge does not require any voice chat events.
    }

    @Override
    public SoundBridge bridge() {
        return bridge;
    }

    public VoicechatApi api() {
        return api;
    }

    @Override
    public void close() {
        SoundBridge current = bridge;
        if (current != null) {
            current.close();
        }
        bridge = null;
    }
}
