package de.jakomi1.project.screen;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Decoder for single images (local files and remote URLs).
 * <p>
 * The image is loaded once on a background thread, converted into a single
 * {@link ScreenFrame} and published to the owning {@link MediaSource}.
 */
public final class ImageMediaDecoder implements MediaDecoder {

    private static final int MAX_WIDTH = 1920;
    private static final int MAX_HEIGHT = 1080;

    private final MediaSource mediaSource;
    private final Path dataFolder;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();

    private volatile String lastError = "none";

    public ImageMediaDecoder(MediaSource mediaSource, Path dataFolder) {
        this.mediaSource = mediaSource;
        this.dataFolder = dataFolder;
    }

    @Override
    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        running.set(true);
        lastError = "none";
        mediaSource.state("connecting");

        Thread thread = new Thread(this::load, "ProjectScreen-" + mediaSource.source().type().id() + "-"
                + mediaSource.source().hashCode());
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void stop() {
        running.set(false);
        started.set(false);
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public String lastError() {
        return lastError;
    }

    private void load() {
        try {
            ScreenSource source = mediaSource.source();
            BufferedImage image = read(source);
            if (image == null) {
                return;
            }

            BufferedImage scaled = scale(image);
            int width = scaled.getWidth();
            int height = scaled.getHeight();
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = scaled.getRGB(x, y) | 0xFF000000;
                }
            }

            mediaSource.offerFrame(new ScreenFrame(pixels, width, height));
            mediaSource.state("playing");
        } catch (Throwable throwable) {
            fail(throwable.getClass().getSimpleName());
        }
    }

    private BufferedImage read(ScreenSource source) {
        if (source.usesRemoteLocation()) {
            return readRemote(source.value());
        }

        Path path = FfmpegSupport.resolveInput(dataFolder, source.value());
        if (path == null) {
            fail("invalid asset path: " + source.value());
            return null;
        }
        if (!Files.isRegularFile(path)) {
            fail("asset not found: " + path);
            return null;
        }

        try (InputStream input = Files.newInputStream(path)) {
            BufferedImage image = ImageIO.read(input);
            if (image == null) {
                fail("unsupported image: " + path.getFileName());
            }
            return image;
        } catch (Throwable throwable) {
            fail("could not read image: " + path.getFileName());
            return null;
        }
    }

    private BufferedImage readRemote(String value) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(value);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(10_000);
            connection.setInstanceFollowRedirects(true);
            try (InputStream input = connection.getInputStream()) {
                BufferedImage image = ImageIO.read(input);
                if (image == null) {
                    fail("unsupported image: " + url.getHost());
                }
                return image;
            }
        } catch (Throwable throwable) {
            fail("could not load image: " + value);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private BufferedImage scale(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= MAX_WIDTH && height <= MAX_HEIGHT) {
            return image;
        }

        double scale = Math.min(MAX_WIDTH / (double) width, MAX_HEIGHT / (double) height);
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));

        BufferedImage target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private void fail(String message) {
        lastError = message == null ? "error" : message;
        running.set(false);
        started.set(false);
        mediaSource.fail(lastError);
    }
}
