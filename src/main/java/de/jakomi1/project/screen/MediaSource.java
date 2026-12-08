package de.jakomi1.project.screen;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime source of one or more screens (remote stream or local media).
 */
public final class MediaSource {

    private final ScreenSource source;
    private final Set<String> screens = ConcurrentHashMap.newKeySet();
    private volatile boolean running;
    private volatile String state = "stopped";
    private volatile String lastError = "none";
    private volatile long lastFrameAgeMillis = -1;
    private final java.util.concurrent.atomic.AtomicLong reconnects = new java.util.concurrent.atomic.AtomicLong();
    private volatile ScreenFrame pendingFrame;
    private volatile boolean frameQueued;

    public MediaSource(ScreenSource source) {
        this.source = source;
    }

    public ScreenSource source() {
        return source;
    }

    public boolean isRunning() {
        return running;
    }

    public String state() {
        return state;
    }

    public String lastError() {
        return lastError;
    }

    public long lastFrameAgeMillis() {
        return lastFrameAgeMillis;
    }

    public long reconnects() {
        return reconnects.get();
    }

    public int screenCount() {
        return screens.size();
    }

    public Set<String> screens() {
        return screens;
    }

    public boolean isAttached(String screenId) {
        return screens.contains(screenId);
    }

    public void attach(String screenId) {
        screens.add(screenId);
    }

    public void detach(String screenId) {
        screens.remove(screenId);
    }

    public void start() {
        running = true;
        state = "connecting";
        frameQueued = false;
        pendingFrame = null;
        lastFrameAgeMillis = -1;
    }

    public void stop() {
        running = false;
        state = "stopped";
        frameQueued = false;
        pendingFrame = null;
    }

    public void offerFrame(ScreenFrame frame) {
        if (frame == null) {
            return;
        }
        pendingFrame = frame;
        frameQueued = true;
        lastFrameAgeMillis = System.currentTimeMillis();
    }

    public boolean hasFrame() {
        return frameQueued;
    }

    public ScreenFrame peekFrame() {
        return pendingFrame;
    }

    public ScreenFrame pollFrame() {
        ScreenFrame frame = pendingFrame;
        pendingFrame = null;
        frameQueued = false;
        return frame;
    }

    public void clearFrame() {
        pendingFrame = null;
        frameQueued = false;
    }

    public void recordFailure() {
        lastError = "error";
        state = "error";
    }
}
