package de.jakomi1.project.screen;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime source of one or more screens (remote stream or local media).
 * <p>
 * Frames and audio are produced by a {@link MediaDecoder} on a background
 * thread. Screens pull the newest frame through {@link #pollFrame()} while
 * audio is pushed to the configured sink as soon as it is decoded.
 */
public final class MediaSource {

    private final ScreenSource source;
    private final MediaDecoderFactory decoderFactory;
    private final Set<String> screens = ConcurrentHashMap.newKeySet();
    private final AtomicReference<ScreenFrame> pendingFrame = new AtomicReference<>();
    private final AtomicLong reconnects = new AtomicLong();

    private volatile MediaDecoder decoder;
    private volatile java.util.function.Consumer<short[]> audioSink;
    private volatile java.util.function.BooleanSupplier demand = () -> true;
    private volatile int targetWidth = -1;
    private volatile int targetHeight = -1;
    private volatile double targetFps = 0.0D;
    private volatile boolean running;
    private volatile String state = "stopped";
    private volatile String lastError = "none";
    private volatile long lastFrameTimestamp = -1;

    public MediaSource(ScreenSource source) {
        this(source, null);
    }

    public MediaSource(ScreenSource source, MediaDecoderFactory decoderFactory) {
        this.source = source;
        this.decoderFactory = decoderFactory;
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
        long timestamp = lastFrameTimestamp;
        return timestamp <= 0 ? -1 : Math.max(0, System.currentTimeMillis() - timestamp);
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

    /**
     * @return the decoder which is currently attached, or {@code null} while the
     * source is not running
     */
    public MediaDecoder decoder() {
        return decoder;
    }

    /**
     * Preferred output resolution for decoders which can render at arbitrary
     * sizes (the web browser). {@code -1} keeps the native size of other media.
     */
    public void targetSize(int width, int height) {
        this.targetWidth = width;
        this.targetHeight = height;
    }

    public int targetWidth() {
        return targetWidth;
    }

    public int targetHeight() {
        return targetHeight;
    }

    /**
     * Preferred output frame rate for decoders which render on demand.
     */
    public void targetFps(double fps) {
        this.targetFps = fps;
    }

    public double targetFps() {
        return targetFps;
    }

    /**
     * Binds a check which tells expensive decoders whether anybody is currently
     * watching. It is evaluated on the decoder thread and may be called often.
     */
    public void demand(java.util.function.BooleanSupplier demand) {
        this.demand = demand == null ? () -> true : demand;
    }

    public boolean hasDemand() {
        try {
            return demand.getAsBoolean();
        } catch (Throwable ignored) {
            return true;
        }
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

    /**
     * Binds the consumer which receives mono 48kHz 16 bit audio frames.
     */
    public void audioSink(java.util.function.Consumer<short[]> sink) {
        this.audioSink = sink;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        state = "connecting";
        pendingFrame.set(null);
        lastFrameTimestamp = -1;

        if (source == null || source.value().isBlank()) {
            state = "idle";
            return;
        }
        if (!source.isValid()) {
            fail("invalid source");
            return;
        }

        MediaDecoderFactory factory = decoderFactory;
        if (factory == null) {
            state = "idle";
            return;
        }

        MediaDecoder next;
        try {
            next = factory.create(this);
        } catch (Throwable throwable) {
            fail(throwable.getClass().getSimpleName());
            return;
        }
        if (next == null) {
            state = "idle";
            return;
        }

        decoder = next;
        try {
            next.start();
        } catch (Throwable throwable) {
            fail(throwable.getClass().getSimpleName());
        }
    }

    public synchronized void stop() {
        running = false;
        state = "stopped";
        pendingFrame.set(null);

        MediaDecoder current = decoder;
        decoder = null;
        if (current != null) {
            try {
                current.stop();
            } catch (Throwable ignored) {
                // stopping is best effort
            }
        }
    }

    public void offerFrame(ScreenFrame frame) {
        if (frame == null) {
            return;
        }
        lastFrameTimestamp = System.currentTimeMillis();
        pendingFrame.set(frame);
    }

    public void publishAudio(short[] pcm) {
        if (pcm == null) {
            return;
        }
        java.util.function.Consumer<short[]> sink = audioSink;
        if (sink == null) {
            return;
        }
        try {
            sink.accept(pcm);
        } catch (Throwable ignored) {
            // audio is best effort and must never break decoding
        }
    }

    public boolean hasFrame() {
        return pendingFrame.get() != null;
    }

    public ScreenFrame peekFrame() {
        return pendingFrame.get();
    }

    public ScreenFrame pollFrame() {
        return pendingFrame.getAndSet(null);
    }

    public void clearFrame() {
        pendingFrame.set(null);
    }

    public void state(String value) {
        if (value != null) {
            state = value;
        }
    }

    public void fail(String message) {
        lastError = message == null || message.isBlank() ? "error" : message;
        state = "error";
        running = false;
    }

    public void recordFailure() {
        fail("error");
    }
}
