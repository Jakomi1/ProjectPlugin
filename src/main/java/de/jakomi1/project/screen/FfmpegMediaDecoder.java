package de.jakomi1.project.screen;

import org.bukkit.Bukkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Media decoder backed by an external ffmpeg process.
 * <p>
 * Video is read as raw {@code rgb24} frames from stdout, audio as raw mono
 * 48kHz signed 16 bit frames from a second process. Local files are looped with
 * {@code -stream_loop -1} and paced with {@code -re}; live streams are read as
 * they arrive.
 * <p>
 * Local files keep their native aspect ratio so the screen only has to letterbox
 * once. Streams are normalised to a fixed 16:9 canvas because their size is not
 * known before the first frame arrives.
 */
public final class FfmpegMediaDecoder implements MediaDecoder {

    private static final int MAX_DECODE_WIDTH = 960;
    private static final int MAX_DECODE_HEIGHT = 540;
    private static final int DECODE_FPS = 20;
    private static final int AUDIO_SAMPLES = 960;
    private static final int AUDIO_BYTES = AUDIO_SAMPLES * 2;

    private final MediaSource mediaSource;
    private final Path dataFolder;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();
    private final List<Thread> threads = new ArrayList<>();

    private volatile String lastError = "none";
    private volatile Process videoProcess;
    private volatile Process audioProcess;
    private volatile DecodeSize decodeSize = new DecodeSize(MAX_DECODE_WIDTH, MAX_DECODE_HEIGHT);

    public FfmpegMediaDecoder(MediaSource mediaSource, Path dataFolder) {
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

        Thread thread = new Thread(this::run, threadName());
        thread.setDaemon(true);
        synchronized (threads) {
            threads.add(thread);
        }
        thread.start();
    }

    @Override
    public void stop() {
        if (!started.compareAndSet(true, false)) {
            running.set(false);
            return;
        }
        running.set(false);
        destroy(videoProcess);
        destroy(audioProcess);
        videoProcess = null;
        audioProcess = null;

        synchronized (threads) {
            for (Thread thread : threads) {
                thread.interrupt();
            }
            threads.clear();
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public String lastError() {
        return lastError;
    }

    private void run() {
        Process video = null;
        Process audio = null;
        try {
            ScreenSource source = mediaSource.source();
            String ffmpeg = FfmpegSupport.ffmpeg();
            if (ffmpeg == null) {
                fail("ffmpeg not found");
                return;
            }

            String input = input(source);
            if (input == null) {
                return;
            }

            boolean live = source.usesRemoteLocation();
            DecodeSize size = decodeSize(input, live);
            decodeSize = size;

            video = startProcess(buildVideoCommand(ffmpeg, input, live, size));
            videoProcess = video;
            startErrorDrainer(video);

            if (supportsAudio(source)) {
                try {
                    audio = startProcess(buildAudioCommand(ffmpeg, input, live));
                    audioProcess = audio;
                    startErrorDrainer(audio);
                    Process audioStream = audio;
                    Thread audioThread = new Thread(() -> readAudio(audioStream), threadName() + "-audio");
                    audioThread.setDaemon(true);
                    synchronized (threads) {
                        threads.add(audioThread);
                    }
                    audioThread.start();
                } catch (Throwable throwable) {
                    // Audio is optional: keep video playing, but record why audio is missing.
                    lastError = "audio-start:" + throwable.getClass().getSimpleName();
                    destroy(audio);
                    audio = null;
                    audioProcess = null;
                }
            }

            readVideo(video, size);

            if (running.get()) {
                fail("ffmpeg stopped unexpectedly");
            }
        } catch (Throwable throwable) {
            if (running.get()) {
                fail(throwable.getClass().getSimpleName()
                        + (throwable.getMessage() == null ? "" : ": " + throwable.getMessage()));
            }
        } finally {
            destroy(video);
            destroy(audio);
            videoProcess = null;
            audioProcess = null;
            running.set(false);
            started.set(false);
            if ("playing".equals(mediaSource.state())) {
                mediaSource.state("stopped");
            }
        }
    }

    private String input(ScreenSource source) {
        if (source == null || !source.isValid()) {
            fail("invalid source");
            return null;
        }

        if (source.usesRemoteLocation()) {
            return source.value();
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
        return path.toString();
    }

    private DecodeSize decodeSize(String input, boolean live) {
        if (!live) {
            FfmpegSupport.VideoInfo info = FfmpegSupport.probe(Path.of(input));
            if (info != null) {
                double scale = Math.min(
                        MAX_DECODE_WIDTH / (double) info.width(),
                        MAX_DECODE_HEIGHT / (double) info.height());
                scale = Math.min(1.0D, scale);
                int width = even(Math.max(2, (int) Math.round(info.width() * scale)));
                int height = even(Math.max(2, (int) Math.round(info.height() * scale)));
                return new DecodeSize(width, height);
            }
        }
        return new DecodeSize(MAX_DECODE_WIDTH, MAX_DECODE_HEIGHT);
    }

    private static int even(int value) {
        return value % 2 == 0 ? value : value - 1;
    }

    private static boolean isConcatInput(String input) {
        if (input == null) {
            return false;
        }
        String lower = input.toLowerCase(Locale.ROOT);
        return lower.endsWith(".ffconcat") || lower.endsWith(".screenlist");
    }

    private List<String> buildVideoCommand(String ffmpeg, String input, boolean live, DecodeSize size) {
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        if (!live) {
            command.add("-re");
            command.add("-stream_loop");
            command.add("-1");
        }
        if (isConcatInput(input)) {
            command.add("-f");
            command.add("concat");
            command.add("-safe");
            command.add("0");
        }
        command.add("-i");
        command.add(input);
        command.add("-an");
        command.add("-vf");
        command.add("fps=" + DECODE_FPS
                + ",scale=" + size.width() + ":" + size.height()
                + ":force_original_aspect_ratio=decrease"
                + ",pad=" + size.width() + ":" + size.height()
                + ":(ow-iw)/2:(oh-ih)/2:black");
        command.add("-f");
        command.add("rawvideo");
        command.add("-pix_fmt");
        command.add("rgb24");
        command.add("pipe:1");
        return command;
    }

    private List<String> buildAudioCommand(String ffmpeg, String input, boolean live) {
        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-hide_banner");
        command.add("-loglevel");
        command.add("error");
        if (!live) {
            command.add("-re");
            command.add("-stream_loop");
            command.add("-1");
        }
        if (isConcatInput(input)) {
            command.add("-f");
            command.add("concat");
            command.add("-safe");
            command.add("0");
        }
        command.add("-i");
        command.add(input);
        command.add("-vn");
        command.add("-f");
        command.add("s16le");
        command.add("-acodec");
        command.add("pcm_s16le");
        command.add("-ac");
        command.add("1");
        command.add("-ar");
        command.add("48000");
        command.add("pipe:1");
        return command;
    }

    private boolean supportsAudio(ScreenSource source) {
        return source.type() == SourceType.VIDEO
                || source.type() == SourceType.RTMP
                || source.type() == SourceType.MJPEG
                || source.type() == SourceType.GIF;
    }

    private Process startProcess(List<String> command) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        return builder.start();
    }

    private void readVideo(Process process, DecodeSize size) {
        if (process == null) {
            return;
        }

        byte[] bytes = new byte[size.frameBytes()];
        try (InputStream input = process.getInputStream()) {
            while (running.get()) {
                if (!readFully(input, bytes)) {
                    break;
                }
                ScreenFrame frame = new ScreenFrame(toPixels(bytes), size.width(), size.height());
                mediaSource.offerFrame(frame);
                if ("connecting".equals(mediaSource.state())) {
                    mediaSource.state("playing");
                }
            }
        } catch (Throwable throwable) {
            if (running.get()) {
                fail(throwable.getClass().getSimpleName());
            }
        }
    }

    private void readAudio(Process process) {
        if (process == null) {
            return;
        }

        byte[] bytes = new byte[AUDIO_BYTES];
        boolean publishedAny = false;
        try (InputStream input = process.getInputStream()) {
            while (running.get()) {
                if (!readFully(input, bytes)) {
                    if (running.get()) {
                        if ("none".equals(lastError)) {
                            lastError = "audio stream ended";
                        }
                        // If audio worked before, restart the whole decoder instead of
                        // continuing muted forever.
                        if (publishedAny) {
                            destroy(videoProcess);
                        }
                    }
                    return;
                }
                short[] samples = new short[AUDIO_SAMPLES];
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                mediaSource.publishAudio(samples);
                publishedAny = true;
            }
        } catch (Throwable ignored) {
            // Expose audio failures for diagnosis and force a clean restart.
            if (running.get()) {
                if ("none".equals(lastError)) {
                    lastError = "audio: " + ignored.getClass().getSimpleName();
                }
                if (publishedAny) {
                    destroy(videoProcess);
                }
            }
        }
    }

    private boolean readFully(InputStream input, byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = input.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                return false;
            }
            offset += read;
        }
        return true;
    }

    private int[] toPixels(byte[] bytes) {
        int[] pixels = new int[bytes.length / 3];
        int target = 0;
        for (int index = 0; index + 2 < bytes.length; index += 3) {
            int red = bytes[index] & 0xFF;
            int green = bytes[index + 1] & 0xFF;
            int blue = bytes[index + 2] & 0xFF;
            pixels[target++] = 0xFF000000 | (red << 16) | (green << 8) | blue;
        }
        return pixels;
    }

    private void startErrorDrainer(Process process) {
        if (process == null) {
            return;
        }
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) {
                        lastError = trimmed;
                    }
                }
            } catch (Throwable ignored) {
                // the process was stopped
            }
        }, threadName() + "-log");
        thread.setDaemon(true);
        synchronized (threads) {
            threads.add(thread);
        }
        thread.start();
    }

    private void fail(String message) {
        lastError = message == null ? "error" : message;
        running.set(false);
        mediaSource.fail(lastError);
        Bukkit.getLogger().warning("[Screen] Decoder failed for " + safeName() + ": " + lastError);
        destroy(videoProcess);
        destroy(audioProcess);
    }

    private String safeName() {
        try {
            return mediaSource == null || mediaSource.source() == null ? "unknown" : mediaSource.source().displayValue();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private void destroy(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.destroy();
            if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (Throwable ignored) {
            try {
                process.destroyForcibly();
            } catch (Throwable ignoredAgain) {
                // ignore
            }
        }
    }

    private String threadName() {
        return "ProjectScreen-" + mediaSource.source().type().id() + "-" + mediaSource.source().hashCode();
    }

    DecodeSize decodeSize() {
        return decodeSize;
    }

    private record DecodeSize(int width, int height) {

        private int frameBytes() {
            return width * height * 3;
        }
    }
}
