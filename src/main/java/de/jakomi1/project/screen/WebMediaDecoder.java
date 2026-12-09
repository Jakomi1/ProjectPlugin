package de.jakomi1.project.screen;

import javafx.animation.AnimationTimer;
import javafx.concurrent.Worker;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.bukkit.Bukkit;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Media decoder which renders a real web page through an off-screen JavaFX
 * {@link WebView}.
 * <p>
 * The page is laid out in a hidden window at the requested screen resolution,
 * snapshotted at the configured frame rate and pushed into the owning
 * {@link MediaSource}. Frames are only produced while a viewer can see the
 * screen, which keeps idle browsers cheap.
 * <p>
 * All JavaFX access happens on the JavaFX application thread. The decoder can
 * be started, stopped and controlled from any thread.
 */
public final class WebMediaDecoder implements MediaDecoder {

    private static final double DEFAULT_FPS = 10.0D;
    private static final int DEFAULT_WIDTH = 960;
    private static final int DEFAULT_HEIGHT = 540;
    private static final int MIN_DIMENSION = 64;
    private static final int MAX_DIMENSION = 1920;

    private final MediaSource source;
    private final String url;

    private volatile WebView view;
    private volatile Stage stage;
    private volatile Scene scene;
    private volatile AnimationTimer timer;
    private volatile boolean running;
    private volatile boolean initialized;
    private volatile String lastError = "none";
    private volatile String currentUrl;
    private volatile long lastSnapshotNanos;
    private volatile long lastWarningMillis;
    private volatile long frames;
    private volatile int viewWidth = DEFAULT_WIDTH;
    private volatile int viewHeight = DEFAULT_HEIGHT;

    public WebMediaDecoder(MediaSource source) {
        this.source = source;
        this.url = source == null || source.source() == null ? "" : source.source().value();
        this.currentUrl = url;
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        lastError = "none";
        if (source != null) {
            source.state("starting");
        }

        if (!JavaFxWebRuntime.start()) {
            fail("javafx-unavailable");
            return;
        }

        JavaFxWebRuntime.runLater("web-start", this::createView);
    }

    private void createView() {
        if (!running || initialized) {
            return;
        }

        int width = clampDimension(source == null ? -1 : source.targetWidth(), DEFAULT_WIDTH);
        int height = clampDimension(source == null ? -1 : source.targetHeight(), DEFAULT_HEIGHT);

        try {
            WebView nextView = new WebView();
            nextView.setContextMenuEnabled(false);
            nextView.setPrefSize(width, height);
            nextView.setMinSize(width, height);
            nextView.setMaxSize(width, height);

            Scene nextScene = new Scene(nextView, width, height);
            Stage nextStage = new Stage(StageStyle.UNDECORATED);
            nextStage.setScene(nextScene);
            nextStage.setOpacity(0.0D);
            nextStage.setX(-30000);
            nextStage.setY(-30000);
            nextStage.setWidth(width);
            nextStage.setHeight(height);
            nextStage.show();

            this.view = nextView;
            this.scene = nextScene;
            this.stage = nextStage;
            this.initialized = true;
            this.viewWidth = width;
            this.viewHeight = height;

            nextView.getEngine().getLoadWorker().stateProperty().addListener((observable, previous, state) -> {
                if (!running) {
                    return;
                }
                if (state == Worker.State.SUCCEEDED) {
                    lastError = "none";
                    if (source != null) {
                        source.state("running");
                    }
                } else if (state == Worker.State.FAILED) {
                    Throwable exception = nextView.getEngine().getLoadWorker().getException();
                    lastError = exception == null
                            ? "load-failed"
                            : exception.getClass().getSimpleName();
                    if (source != null) {
                        source.state("error");
                    }
                    warn("load failed url=" + StreamUrlSanitizer.mask(currentUrl)
                            + " error=" + lastError);
                }
            });

            if (source != null) {
                source.state("loading");
            }
            nextView.getEngine().load(url);
            startTimer();
        } catch (Throwable throwable) {
            fail("init:" + throwable.getClass().getSimpleName());
            warn("web view could not be created: " + throwable);
        }
    }

    private void startTimer() {
        double fps = source == null ? DEFAULT_FPS : source.targetFps();
        if (!Double.isFinite(fps) || fps <= 0.0D) {
            fps = DEFAULT_FPS;
        }
        fps = Math.max(1.0D, Math.min(20.0D, fps));
        long intervalNanos = Math.max(20_000_000L, Math.round(1_000_000_000.0D / fps));

        AnimationTimer nextTimer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (!running) {
                    return;
                }
                if (source != null && !source.hasDemand()) {
                    lastSnapshotNanos = now;
                    return;
                }
                if (now - lastSnapshotNanos < intervalNanos) {
                    return;
                }
                lastSnapshotNanos = now;
                snapshot();
            }
        };
        timer = nextTimer;
        nextTimer.start();
    }

    private void snapshot() {
        WebView current = view;
        if (current == null) {
            return;
        }
        try {
            WritableImage image = current.snapshot(null, null);
            if (image == null) {
                return;
            }
            int width = (int) Math.round(image.getWidth());
            int height = (int) Math.round(image.getHeight());
            if (width <= 0 || height <= 0 || image.getPixelReader() == null) {
                return;
            }
            int[] pixels = new int[width * height];
            image.getPixelReader().getPixels(0, 0, width, height,
                    PixelFormat.getIntArgbInstance(), pixels, 0, width);
            viewWidth = width;
            viewHeight = height;
            if (source != null && running) {
                source.offerFrame(new ScreenFrame(pixels, width, height));
                frames++;
            }
            lastError = "none";
        } catch (Throwable throwable) {
            lastError = "snapshot:" + throwable.getClass().getSimpleName();
            warn("snapshot failed: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
        }
    }

    @Override
    public void stop() {
        running = false;

        WebView oldView = view;
        Stage oldStage = stage;
        AnimationTimer oldTimer = timer;

        view = null;
        stage = null;
        scene = null;
        timer = null;
        initialized = false;

        JavaFxWebRuntime.runLater("web-stop", () -> {
            if (oldTimer != null) {
                try {
                    oldTimer.stop();
                } catch (Throwable ignored) {
                    // the timer may already be stopped
                }
            }
            if (oldView != null) {
                try {
                    oldView.getEngine().load("about:blank");
                } catch (Throwable ignored) {
                    // the engine may already be disposed
                }
            }
            if (oldStage != null) {
                try {
                    oldStage.close();
                } catch (Throwable ignored) {
                    // closing is best effort
                }
            }
        });
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public String lastError() {
        return lastError;
    }

    public String url() {
        return currentUrl;
    }

    // ------------------------------------------------------------------
    // interaction
    // ------------------------------------------------------------------

    /**
     * Types text into the focused element of the page using real key events, so
     * JavaScript listeners and default browser behavior are triggered.
     */
    public boolean sendText(String text) {
        if (text == null || text.isEmpty() || !running) {
            return false;
        }
        return JavaFxWebRuntime.runLater("web-input", () -> {
            WebView current = view;
            if (current == null) {
                return;
            }
            focusPage(current);
            for (int index = 0; index < text.length(); ) {
                int codePoint = text.codePointAt(index);
                index += Character.charCount(codePoint);
                String character = new String(Character.toChars(codePoint));
                if ("\n".equals(character) || "\r".equals(character)) {
                    fireKey(current, KeyCode.ENTER, KeyEvent.KEY_PRESSED, "\r", false);
                    fireKey(current, KeyCode.ENTER, KeyEvent.KEY_TYPED, "\r", false);
                    fireKey(current, KeyCode.ENTER, KeyEvent.KEY_RELEASED, "\r", false);
                } else {
                    Event.fireEvent(current, new KeyEvent(KeyEvent.KEY_TYPED, character, "",
                            KeyCode.UNDEFINED, false, false, false, false));
                }
            }
        });
    }

    /**
     * Sends a named key (for example {@code ENTER} or {@code BACKSPACE}) to the
     * focused element. Supported actions are {@code pressdown}, {@code pressup}
     * and {@code click}.
     */
    public boolean handleKey(String keyName, String action) {
        KeyCode code = resolveKeyCode(keyName);
        if (code == null || !running) {
            return false;
        }

        String normalizedAction = action == null ? "" : action.toLowerCase(Locale.ROOT);
        boolean down = normalizedAction.equals("pressdown") || normalizedAction.equals("click");
        boolean up = normalizedAction.equals("pressup") || normalizedAction.equals("click");
        if (!down && !up) {
            return false;
        }

        String character = typedCharacter(code);

        return JavaFxWebRuntime.runLater("web-key", () -> {
            WebView current = view;
            if (current == null) {
                return;
            }
            focusPage(current);
            if (down) {
                fireKey(current, code, KeyEvent.KEY_PRESSED, character, false);
                if (!character.isEmpty()) {
                    fireKey(current, code, KeyEvent.KEY_TYPED, character, true);
                }
            }
            if (up) {
                fireKey(current, code, KeyEvent.KEY_RELEASED, character, false);
            }
        });
    }

    /**
     * Clicks into the page. The position is given as a fraction of the browser
     * viewport, so callers do not need to know the render resolution.
     *
     * @param xRatio horizontal position between 0.0 (left) and 1.0 (right)
     * @param yRatio vertical position between 0.0 (top) and 1.0 (bottom)
     * @param button {@code left}, {@code right} or {@code middle}
     */
    public boolean click(double xRatio, double yRatio, String button) {
        if (!running || !Double.isFinite(xRatio) || !Double.isFinite(yRatio)) {
            return false;
        }

        double clampedX = Math.max(0.0D, Math.min(1.0D, xRatio));
        double clampedY = Math.max(0.0D, Math.min(1.0D, yRatio));
        String normalizedButton = button == null ? "left" : button.toLowerCase(Locale.ROOT);
        int buttonIndex = switch (normalizedButton) {
            case "right", "secondary" -> 2;
            case "middle", "wheel" -> 1;
            default -> 0;
        };

        return JavaFxWebRuntime.runLater("web-click", () -> {
            WebView current = view;
            if (current == null) {
                return;
            }

            double x = Math.round(clampedX * Math.max(1, viewWidth - 1));
            double y = Math.round(clampedY * Math.max(1, viewHeight - 1));

            // JavaFX does not forward synthetic AWT style mouse events into the
            // page reliably. Dispatching the DOM events on the element below the
            // cursor triggers the same listeners and default actions while the
            // keyboard input still uses real key events (see sendText).
            String script = "(function(){"
                    + "var x=" + (int) x + ",y=" + (int) y + ",b=" + buttonIndex + ";"
                    + "var el=document.elementFromPoint(x,y);"
                    + "if(!el){return 'none';}"
                    + "var opts={bubbles:true,cancelable:true,view:window,clientX:x,clientY:y,button:b};"
                    + "try{el.dispatchEvent(new MouseEvent('mousedown',opts));}catch(e){}"
                    + "try{el.dispatchEvent(new MouseEvent('mouseup',opts));}catch(e){}"
                    + "try{el.dispatchEvent(new MouseEvent('click',opts));}catch(e){}"
                    + "if(b===2){try{el.dispatchEvent(new MouseEvent('contextmenu',opts));}catch(e){}}"
                    + "try{el.focus();}catch(e){}"
                    + "return el.tagName;"
                    + "})()";

            try {
                Object target = current.getEngine().executeScript(script);
                if (ScreenDebug.enabled()) {
                    ScreenDebug.info("[Browser] click " + (int) x + "," + (int) y + " target=" + target);
                }
            } catch (Throwable throwable) {
                lastError = "click:" + throwable.getClass().getSimpleName();
                warn("click failed: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
            }
        });
    }

    public boolean executeJavaScript(String script) {
        if (script == null || script.isBlank() || !running) {
            return false;
        }
        String code = loadScript(script);

        return JavaFxWebRuntime.runLater("web-js", () -> {
            WebView current = view;
            if (current == null) {
                return;
            }
            try {
                current.getEngine().executeScript(code);
            } catch (Throwable throwable) {
                lastError = "js:" + throwable.getClass().getSimpleName();
                warn("javascript failed: " + throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
            }
        });
    }

    public boolean reload() {
        if (!running) {
            return false;
        }
        return JavaFxWebRuntime.runLater("web-reload", () -> {
            WebView current = view;
            if (current != null) {
                current.getEngine().reload();
            }
        });
    }

    public boolean loadUrl(String newUrl) {
        if (newUrl == null || newUrl.isBlank() || !running) {
            return false;
        }
        currentUrl = newUrl.trim();
        return JavaFxWebRuntime.runLater("web-load", () -> {
            WebView current = view;
            if (current != null) {
                current.getEngine().load(currentUrl);
            }
        });
    }

    /**
     * Resizes the hidden browser window. Called when the display geometry
     * changes while the page is already running.
     */
    public boolean resize(int width, int height) {
        int safeWidth = clampDimension(width, DEFAULT_WIDTH);
        int safeHeight = clampDimension(height, DEFAULT_HEIGHT);
        if (!running) {
            return false;
        }
        return JavaFxWebRuntime.runLater("web-resize", () -> {
            WebView current = view;
            Stage currentStage = stage;
            if (current == null) {
                return;
            }
            current.setPrefSize(safeWidth, safeHeight);
            current.setMinSize(safeWidth, safeHeight);
            current.setMaxSize(safeWidth, safeHeight);
            current.resize(safeWidth, safeHeight);
            viewWidth = safeWidth;
            viewHeight = safeHeight;
            if (currentStage != null) {
                currentStage.setWidth(safeWidth);
                currentStage.setHeight(safeHeight);
            }
        });
    }

    public long renderedFrames() {
        return frames;
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void focusPage(WebView current) {
        Scene currentScene = scene;
        if (currentScene != null && currentScene.getRoot() != null) {
            currentScene.getRoot().requestFocus();
        }
        current.requestFocus();
    }

    private static void fireKey(WebView view, KeyCode code, javafx.event.EventType<KeyEvent> type,
                                String character, boolean typed) {
        Event.fireEvent(view, new KeyEvent(type,
                typed ? character : "",
                typed ? "" : character,
                typed ? KeyCode.UNDEFINED : code,
                false, false, false, false));
    }

    private static String typedCharacter(KeyCode code) {
        if (code == null) {
            return "";
        }
        if (code.isLetterKey() || code.isDigitKey()) {
            String character = code.getChar();
            return character == null ? "" : character;
        }
        return switch (code) {
            case SPACE -> " ";
            case ENTER -> "\r";
            case TAB -> "\t";
            case BACK_SPACE -> "\b";
            case ESCAPE -> "\u001B";
            default -> "";
        };
    }

    private static KeyCode resolveKeyCode(String keyName) {
        if (keyName == null || keyName.isBlank()) {
            return null;
        }
        String normalized = keyName.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        if (normalized.equals("BACKSPACE")) {
            normalized = "BACK_SPACE";
        } else if (normalized.equals("RETURN")) {
            normalized = "ENTER";
        } else if (normalized.equals("CONTROL")) {
            normalized = "CONTROL";
        } else if (normalized.length() == 1 && Character.isDigit(normalized.charAt(0))) {
            normalized = "DIGIT" + normalized;
        }
        return KeyCode.getKeyCode(normalized);
    }

    private String loadScript(String script) {
        String trimmed = script.trim();
        if (!trimmed.toLowerCase(Locale.ROOT).endsWith(".js")) {
            return script;
        }
        try {
            Path path = Path.of(trimmed);
            if (Files.isRegularFile(path)) {
                return Files.readString(path, StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
            // treat it as inline code when the path cannot be read
        }
        return script;
    }

    private static int clampDimension(int value, int fallback) {
        int result = value <= 0 ? fallback : value;
        return Math.max(MIN_DIMENSION, Math.min(MAX_DIMENSION, result));
    }

    private void fail(String message) {
        running = false;
        lastError = message;
        if (source != null) {
            source.fail(message);
        }
        warn("decoder disabled: " + message);
    }

    private void warn(String message) {
        long now = System.currentTimeMillis();
        if (now - lastWarningMillis < 5_000L) {
            return;
        }
        lastWarningMillis = now;
        Bukkit.getLogger().warning("[Browser] " + message);
    }
}
