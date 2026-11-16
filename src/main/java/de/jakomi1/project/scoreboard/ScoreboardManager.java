package de.jakomi1.project.scoreboard;

import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import io.papermc.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ScoreboardManager implements Manager {

    private final ProjectServer server;
    private final TabNumberListener listener;

    private final Map<UUID, Integer> values = new ConcurrentHashMap<>();
    private final Set<UUID> initializedViewers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PlayerScoreEntry> scoreEntries = new ConcurrentHashMap<>();

    private record PlayerScoreEntry(int score, Component display) {
    }

    private String objectiveName = "project_tab";

    private Scoreboard scoreboard;
    private Objective templateObjective;
    private ClientboundSetObjectivePacket addObjectivePacket;
    private ClientboundSetObjectivePacket removeObjectivePacket;
    private ClientboundSetDisplayObjectivePacket displayPacket;

    private boolean enabled;

    public ScoreboardManager(ProjectServer server) {
        this.server = server;
        this.listener = new TabNumberListener(this);
        rebuildTemplates();
    }

    public ScoreboardManager objectiveName(String objectiveName) {
        if (objectiveName == null || objectiveName.isBlank()) return this;

        this.objectiveName = objectiveName;
        rebuildTemplates();
        return this;
    }

    public String objectiveName() {
        return objectiveName;
    }

    @Override
    public ScoreboardManager enable() {
        if (enabled) return this;
        enabled = true;

        listener.register(server.plugin());
        return this;
    }

    @Override
    public void disable() {
        if (!enabled) return;
        enabled = false;

        listener.unregister();
        resetAll();
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public ScoreboardManager setTabNumber(Player player, int number) {
        if (player == null) return this;

        values.put(player.getUniqueId(), number);
        sendScoreToAllViewers(player, number);
        return this;
    }

    public ScoreboardManager removeTabNumber(Player player) {
        if (player == null) return this;

        values.remove(player.getUniqueId());

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            sendObjectiveIfNeeded(viewer);

            ((CraftPlayer) viewer).getHandle().connection.send(
                    new ClientboundSetScorePacket(
                            player.getName(),
                            objectiveName,
                            0,
                            Optional.empty(),
                            Optional.empty()
                    )
            );
        }
        return this;
    }

    public ScoreboardManager clear(Player player) {
        return removeTabNumber(player);
    }

    public int getTabNumber(Player player) {
        if (player == null) return 0;

        Integer value = values.get(player.getUniqueId());
        return value != null ? value : 0;
    }

    /**
     * Setzt eine individuelle Scoreboard-Zeile fuer einen Spieler in der Tab-
     * Anzeige. Das Score bestimmt die Position, der Component die Anzeige.
     */
    public ScoreboardManager setPlayerScore(Player player, int score, Component displayName) {
        if (player == null) return this;

        scoreEntries.put(player.getUniqueId(), new PlayerScoreEntry(score, displayName));

        // Die Zeile gehoert dem Zielspieler (Score-Holder = Spielername).
        // Jeder Viewer bekommt dieselbe Zeile; die Anzeige darf niemals aus
        // dem Namen des Viewers gebaut werden.
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            sendScoreLine(viewer, player.getName(), score, displayName);
        }

        return this;
    }

    /**
     * Entfernt die Scoreboard-Zeile eines Spielers aus der Tab-Anzeige.
     */
    public ScoreboardManager removePlayerScore(Player player) {
        if (player == null) return this;

        scoreEntries.remove(player.getUniqueId());
        sendScoreToAllViewers(player, 0);
        return this;
    }

    /**
     * Liefert die zuletzt gesetzte Scoreboard-Zeile eines Spielers.
     */
    public int getPlayerScore(Player player) {
        if (player == null) return 0;
        PlayerScoreEntry entry = scoreEntries.get(player.getUniqueId());
        return entry == null ? 0 : entry.score();
    }

    public void resetAll() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            var connection = ((CraftPlayer) viewer).getHandle().connection;
            if (connection != null) {
                connection.send(removeObjectivePacket);
            }
        }
        initializedViewers.clear();
        scoreEntries.clear();
    }

    public void clearViewer(Player viewer) {
        if (viewer == null) return;

        initializedViewers.remove(viewer.getUniqueId());
    }

    public void sendFullSync(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;

        sendObjectiveIfNeeded(viewer);

        for (Map.Entry<UUID, Integer> entry : values.entrySet()) {
            Player target = Bukkit.getPlayer(entry.getKey());
            if (target != null && target.isOnline()) {
                ((CraftPlayer) viewer).getHandle().connection.send(
                        new ClientboundSetScorePacket(
                                target.getName(),
                                objectiveName,
                                entry.getValue(),
                                Optional.empty(),
                                Optional.empty()
                        )
                );
            }
        }

        // Individuelle Zeilen zuletzt senden, damit sie eine eventuell
        // vorhandene reine Tab-Nummer desselben Holders ueberschreiben.
        for (Map.Entry<UUID, PlayerScoreEntry> entry : scoreEntries.entrySet()) {
            Player target = Bukkit.getPlayer(entry.getKey());
            if (target == null || !target.isOnline()) continue;

            PlayerScoreEntry scoreEntry = entry.getValue();
            sendScoreLine(viewer, target.getName(), scoreEntry.score(), scoreEntry.display());
        }
    }

    private void sendScoreToAllViewers(Player target, int number) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            sendScoreLine(viewer, target.getName(), number, null);
        }
    }

    /**
     * Sendet eine einzelne Scoreboard-Zeile an einen Tab-Viewer. Der Holder
     * ist der Spieler, dem die Zeile gehoert; der Viewer ist nur der Empfaenger.
     */
    private void sendScoreLine(Player viewer, String holder, int score, Component displayName) {
        if (viewer == null || !viewer.isOnline() || holder == null) return;

        sendObjectiveIfNeeded(viewer);

        var connection = ((CraftPlayer) viewer).getHandle().connection;
        if (connection == null) return;

        Optional<net.minecraft.network.chat.Component> display = Optional.empty();
        if (displayName != null) {
            net.minecraft.network.chat.Component component = toVanilla(displayName, "");
            if (component != null) {
                display = Optional.of(component);
            }
        }

        connection.send(new ClientboundSetScorePacket(
                holder,
                objectiveName,
                score,
                display,
                Optional.empty()
        ));
    }

    /**
     * Wandelt einen Adventure-Component in den NMS-Typ um, den die
     * Scoreboard-Pakete erwarten. Der Fallback greift nur, wenn Paper keine
     * Konvertierung liefert.
     */
    private net.minecraft.network.chat.Component toVanilla(Component component, String fallback) {
        Object nms = PaperAdventure.asVanilla(component);
        if (nms instanceof net.minecraft.network.chat.Component converted) {
            return converted;
        }
        return net.minecraft.network.chat.Component.literal(fallback == null ? "" : fallback);
    }

    private void sendObjectiveIfNeeded(Player viewer) {
        if (viewer == null || !viewer.isOnline()) return;

        UUID viewerId = viewer.getUniqueId();

        if (initializedViewers.add(viewerId)) {
            var connection = ((CraftPlayer) viewer).getHandle().connection;

            connection.send(removeObjectivePacket);
            connection.send(addObjectivePacket);
            connection.send(displayPacket);
        }
    }

    private void rebuildTemplates() {
        this.scoreboard = new Scoreboard();
        this.templateObjective = scoreboard.addObjective(
                objectiveName,
                ObjectiveCriteria.DUMMY,
                toVanilla(Component.text("Tab", NamedTextColor.GRAY), "Tab"),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null
        );

        this.addObjectivePacket = new ClientboundSetObjectivePacket(
                templateObjective,
                ClientboundSetObjectivePacket.METHOD_ADD
        );

        this.removeObjectivePacket = new ClientboundSetObjectivePacket(
                templateObjective,
                ClientboundSetObjectivePacket.METHOD_REMOVE
        );

        this.displayPacket = new ClientboundSetDisplayObjectivePacket(
                DisplaySlot.LIST,
                templateObjective
        );
    }

    public ProjectServer server() {
        return server;
    }
}
