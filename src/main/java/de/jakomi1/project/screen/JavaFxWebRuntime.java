package de.jakomi1.project.screen;

import javafx.application.Platform;
import org.bukkit.Bukkit;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Owns the single JavaFX toolkit used by all in-game web browsers.
 * <p>
 * JavaFX can only be started once per JVM, so this runtime keeps the startup
 * lazy and idempotent. All browser work happens on the JavaFX application
 * thread; the rest of the plugin only schedules work through {@link #runLater}.
 * When the environment cannot provide a JavaFX toolkit (for example a truly
 * headless host) the runtime fails soft and every other screen type keeps
 * working.
 */
public final class JavaFxWebRuntime {

    private static final Object LOCK = new Object();

    private static volatile boolean started;
    private static volatile boolean exited;
    private static volatile boolean failed;
    private static volatile String failure = "none";

    private JavaFxWebRuntime() {
    }

    /**
     * Starts the toolkit if it is not running yet.
     *
     * @return {@code true} if browser work can be scheduled
     */
    public static boolean start() {
        if (started) {
            return true;
        }
        if (failed || exited) {
            return false;
        }

        synchronized (LOCK) {
            if (started) {
                return true;
            }
            if (failed || exited) {
                return false;
            }

            CountDownLatch ready = new CountDownLatch(1);
            try {
                Platform.startup(() -> {
                    try {
                        Platform.setImplicitExit(false);
                    } finally {
                        ready.countDown();
                    }
                });
            } catch (IllegalStateException alreadyRunning) {
                // The toolkit was initialized earlier in this JVM (for example
                // by another plugin). We can still schedule work on it.
                started = true;
                return true;
            } catch (Throwable throwable) {
                fail("startup", throwable);
                return false;
            }

            try {
                if (!ready.await(30, TimeUnit.SECONDS)) {
                    fail("startup-timeout", null);
                    return false;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("startup-interrupted", interrupted);
                return false;
            }

            started = true;
            Bukkit.getLogger().info("[Browser] JavaFX toolkit started.");
            return true;
        }
    }

    public static boolean isAvailable() {
        return started && !failed && !exited;
    }

    /**
     * Stops the JavaFX toolkit. Called when the plugin is disabled so the
     * non-daemon JavaFX thread cannot keep the server JVM alive. A JVM which
     * already exited JavaFX cannot restart it, therefore web screens stay
     * disabled after a plugin reload.
     */
    public static void shutdown() {
        if (!started || exited) {
            return;
        }
        exited = true;
        try {
            Platform.exit();
        } catch (Throwable throwable) {
            if (ScreenDebug.enabled()) {
                throwable.printStackTrace();
            }
        }
    }

    public static String failure() {
        return failure;
    }

    /**
     * Schedules work on the JavaFX application thread. The task may run after
     * the calling component was stopped, therefore callers must re-check their
     * own running state inside the task.
     *
     * @return {@code false} if the toolkit is unavailable or the task could not
     * be scheduled
     */
    public static boolean runLater(String label, Runnable task) {
        if (task == null) {
            return false;
        }
        if (!start()) {
            return false;
        }
        try {
            Platform.runLater(() -> {
                try {
                    task.run();
                } catch (Throwable throwable) {
                    Bukkit.getLogger().warning("[Browser] " + label + " failed: "
                            + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
                    if (ScreenDebug.enabled()) {
                        throwable.printStackTrace();
                    }
                }
            });
            return true;
        } catch (Throwable throwable) {
            Bukkit.getLogger().warning("[Browser] Could not schedule " + label + ": "
                    + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
            return false;
        }
    }

    private static void fail(String reason, Throwable throwable) {
        failed = true;
        failure = throwable == null
                ? reason
                : reason + ":" + throwable.getClass().getSimpleName() + ":" + throwable.getMessage();
        Bukkit.getLogger().warning("[Browser] JavaFX is unavailable (" + failure
                + "). Web screens stay disabled, all other screens keep working.");
        if (throwable != null && ScreenDebug.enabled()) {
            throwable.printStackTrace();
        }
    }
}
