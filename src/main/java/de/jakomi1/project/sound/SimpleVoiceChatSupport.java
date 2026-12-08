package de.jakomi1.project.sound;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import org.bukkit.Bukkit;

import java.util.function.Consumer;

/**
 * Bootstraps the Simple Voice Chat bridge.
 * <p>
 * This class references voice chat types and therefore must only be loaded when
 * the voice chat plugin is present. {@code ProjectServer} guards the call to
 * {@link #install(Consumer)} accordingly.
 */
public final class SimpleVoiceChatSupport {

    private SimpleVoiceChatSupport() {
    }

    /**
     * Registers a voice chat plugin which creates the sound bridge.
     *
     * @return the installed handle, or {@code null} if the service is unavailable
     */
    public static SoundBridgeInstaller install(Consumer<SoundBridge> listener) {
        BukkitVoicechatService service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) {
            return null;
        }

        SimpleVoiceChatPlugin plugin = new SimpleVoiceChatPlugin(listener);
        service.registerPlugin(plugin);
        return plugin;
    }
}
