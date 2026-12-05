
package de.jakomi1.project.invsee.session;

import de.jakomi1.project.ProjectServer;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

public final class InvseeSessionManager extends SessionManager {

    public InvseeSessionManager(ProjectServer server) {
        super(server.plugin());
    }

    @Override
    protected InvseeSession createSession(OfflinePlayer offlinePlayer, UUID subscriber) {
        InvseeSession invseeSession = new InvseeSession(plugin(), offlinePlayer, subscriber);
        addSession(invseeSession);
        return invseeSession;
    }
}
