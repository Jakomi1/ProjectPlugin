
package de.jakomi1.project.ecsee.session;

import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.invsee.session.SessionManager;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

public final class EcseeSessionManager extends SessionManager {

    public EcseeSessionManager(ProjectServer server) {
        super(server.plugin());
    }

    @Override
    protected EcseeSession createSession(OfflinePlayer offlinePlayer, UUID subscriber) {
        EcseeSession session = new EcseeSession(plugin(), offlinePlayer, subscriber);
        addSession(session);
        return session;
    }
}
