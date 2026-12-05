package de.jakomi1.project.worldcycle;

import de.jakomi1.project.Manager;
import de.jakomi1.project.ProjectServer;
import de.jakomi1.project.state.ServerState;
import de.jakomi1.scheduler.Scheduler;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.GameRules;
import org.bukkit.World;

import java.util.Map;
import java.util.WeakHashMap;

public final class WorldCycleManager implements Manager {

    public static final long DEFAULT_LOCKED_TIME = 6000L;

    private final ProjectServer server;
    private final Map<World, Boolean> previousAdvanceTime = new WeakHashMap<>();
    private final Map<World, Boolean> previousAdvanceWeather = new WeakHashMap<>();

    private long lockedTime = DEFAULT_LOCKED_TIME;
    private boolean enabled;
    private Scheduler.Task task;

    public WorldCycleManager(ProjectServer server) {
        this.server = server;
    }

    @Override
    public WorldCycleManager enable() {
        if (enabled) {
            return this;
        }

        enabled = true;

        task = server.scheduler().runTimer(
                () -> sync(server.stateManager().currentState()),
                1L,
                1L
        );

        return this;
    }

    @Override
    public void disable() {
        if (!enabled) {
            return;
        }

        enabled = false;

        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public boolean defaultState() {
        return false;
    }

    public ProjectServer server() {
        return server;
    }

    public WorldCycleManager lockedTime(long lockedTime) {
        this.lockedTime = lockedTime;
        return this;
    }

    public long lockedTime() {
        return lockedTime;
    }

    public void sync(ServerState state) {
        if (state == ServerState.STARTED) {
            release();
            return;
        }

        lock();
    }

    public void lock() {
        runOnGlobal(this::lockNow);
    }

    public void release() {
        if (previousAdvanceTime.isEmpty() && previousAdvanceWeather.isEmpty()) {
            return;
        }

        runOnGlobal(this::releaseNow);
    }

    private void runOnGlobal(Runnable task) {
        if (Bukkit.isGlobalTickThread()) {
            task.run();
            return;
        }

        server.scheduler().runGlobal(task);
    }

    private void lockNow() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() != World.Environment.NORMAL) {
                continue;
            }

            remember(world);

            if (world.getTime() != lockedTime) {
                world.setTime(lockedTime);
            }

            setRule(world, GameRules.ADVANCE_TIME, false);
            setRule(world, GameRules.ADVANCE_WEATHER, false);

            if (world.hasStorm()) {
                world.setStorm(false);
            }

            if (world.isThundering()) {
                world.setThundering(false);
            }
        }
    }

    private void releaseNow() {
        for (World world : Bukkit.getWorlds()) {
            Boolean advanceTime = previousAdvanceTime.remove(world);
            Boolean advanceWeather = previousAdvanceWeather.remove(world);

            if (advanceTime != null) {
                setRule(world, GameRules.ADVANCE_TIME, advanceTime);
            }

            if (advanceWeather != null) {
                setRule(world, GameRules.ADVANCE_WEATHER, advanceWeather);
            }
        }
    }

    private void remember(World world) {
        if (!previousAdvanceTime.containsKey(world)) {
            previousAdvanceTime.put(world, world.getGameRuleValue(GameRules.ADVANCE_TIME));
        }

        if (!previousAdvanceWeather.containsKey(world)) {
            previousAdvanceWeather.put(world, world.getGameRuleValue(GameRules.ADVANCE_WEATHER));
        }
    }

    private void setRule(World world, GameRule<Boolean> rule, boolean value) {
        if (world.getGameRuleValue(rule) == null) {
            return;
        }

        world.setGameRule(rule, value);
    }
}
