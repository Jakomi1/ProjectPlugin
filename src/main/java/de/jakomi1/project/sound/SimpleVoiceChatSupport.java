package de.jakomi1.project.sound;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import org.bukkit.Bukkit;

import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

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
        try {
            BukkitVoicechatService service = Bukkit.getServicesManager().load(BukkitVoicechatService.class);
            if (service == null) {
                logger().log(Level.WARNING, "Simple Voice Chat bridge could not be installed: service not available");
                return null;
            }

            SimpleVoiceChatPlugin plugin = new SimpleVoiceChatPlugin(listener);
            service.registerPlugin(plugin);
            return plugin;
        } catch (Throwable throwable) {
            logger().log(Level.WARNING, "Simple Voice Chat bridge could not be installed: "
                    + throwable.getClass().getName() + ": " + throwable.getMessage(), throwable);
            return null;
        }
    }

    private static Logger logger() {
        return Bukkit.getLogger();
    }
}
