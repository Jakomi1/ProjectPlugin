package de.jakomi1.project.screen;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Locates the ffmpeg/ffprobe executables and probes local media files.
 * <p>
 * The executables are resolved in this order: explicit system properties,
 * environment variables, the {@code PATH}, and a few well known installation
 * directories. Everything is cached after the first successful lookup.
 */
public final class FfmpegSupport {

    private static final String FFMPEG_PROPERTY = "project.ffmpeg";
    private static final String FFPROBE_PROPERTY = "project.ffprobe";
    private static final String FFMPEG_ENV = "FFMPEG_PATH";
    private static final String FFPROBE_ENV = "FFPROBE_PATH";

    private static String ffmpegPath;
    private static String ffprobePath;
    private static boolean ffmpegResolved;
    private static boolean ffprobeResolved;

    private FfmpegSupport() {
    }

    public static synchronized String ffmpeg() {
        if (!ffmpegResolved) {
            ffmpegPath = resolve("ffmpeg", FFMPEG_PROPERTY, FFMPEG_ENV);
            ffmpegResolved = true;
        }
        return ffmpegPath;
    }

    public static synchronized String ffprobe() {
        if (!ffprobeResolved) {
            ffprobePath = resolve("ffprobe", FFPROBE_PROPERTY, FFPROBE_ENV);
            ffprobeResolved = true;
        }
        return ffprobePath;
    }

    public static boolean isAvailable() {
        return ffmpeg() != null;
    }

    /**
     * Resolves a configured input against the plugin data folder.
     */
    public static Path resolveInput(Path dataFolder, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(value.trim());
            if (!path.isAbsolute() && dataFolder != null) {
                path = dataFolder.resolve(path);
            }
            return path.normalize();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * Reads the dimensions, frame rate and duration of a local video file.
     *
     * @return the probe result, or {@code null} if the file cannot be probed
     */
    public static VideoInfo probe(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }

        if (isConcatList(file)) {
            Path first = firstConcatEntry(file);
            if (first != null) {
                VideoInfo info = probe(first);
                if (info != null) {
                    return info;
                }
            }
        }
        String ffprobe = ffprobe();
        if (ffprobe == null) {
            return null;
        }

        List<String> command = List.of(
                ffprobe,
                "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=width,height,r_frame_rate:format=duration",
                "-of", "default=noprint_wrappers=1",
                file.toString());

        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            process = builder.start();

            int width = 0;
            int height = 0;
            double fps = 0;
            double duration = 0;

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int separator = line.indexOf('=');
                    if (separator < 0) {
                        continue;
                    }
                    String key = line.substring(0, separator).trim().toLowerCase(Locale.ROOT);
                    String value = line.substring(separator + 1).trim();
                    switch (key) {
                        case "width" -> width = parseInt(value, width);
                        case "height" -> height = parseInt(value, height);
                        case "r_frame_rate" -> fps = parseRate(value, fps);
                        case "duration" -> duration = parseDouble(value, duration);
                        default -> {
                            // ignored
                        }
                    }
                }
            }

            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                return null;
            }
            if (width <= 0 || height <= 0) {
                return null;
            }
            return new VideoInfo(width, height, fps <= 0 ? 24 : fps, duration);
        } catch (Throwable throwable) {
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static double parseDouble(String value, double fallback) {
        try {
            return Double.parseDouble(value);
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static double parseRate(String value, double fallback) {
        int slash = value.indexOf('/');
        if (slash <= 0) {
            return parseDouble(value, fallback);
        }
        double numerator = parseDouble(value.substring(0, slash), 0);
        double denominator = parseDouble(value.substring(slash + 1), 0);
        if (numerator <= 0 || denominator <= 0) {
            return fallback;
        }
        return numerator / denominator;
    }

    private static String resolve(String name, String property, String environment) {
        String explicit = System.getProperty(property);
        if (explicit != null && !explicit.isBlank()) {
            Path path = safePath(explicit);
            if (path != null && Files.isRegularFile(path)) {
                return path.toString();
            }
        }

        String env = System.getenv(environment);
        if (env != null && !env.isBlank()) {
            Path path = safePath(env);
            if (path != null && Files.isRegularFile(path)) {
                return path.toString();
            }
        }

        if (works(name)) {
            return name;
        }

        for (Path candidate : candidates(name)) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }

    private static boolean works(String name) {
        try {
            Process process = new ProcessBuilder(name, "-version")
                    .redirectErrorStream(true)
                    .start();
            try {
                process.getInputStream().readAllBytes();
            } catch (IOException ignored) {
                // ignore
            }
            return process.waitFor(5, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (Throwable throwable) {
            return false;
        }
    }

    private static List<Path> candidates(String name) {
        List<Path> candidates = new ArrayList<>();
        String executable = isWindows() ? name + ".exe" : name;

        if (isWindows()) {
            String programFiles = System.getenv("ProgramFiles");
            if (programFiles != null) {
                Path root = Path.of(programFiles);
                candidates.add(root.resolve("ffmpeg").resolve("bin").resolve(executable));
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(root, "ffmpeg*")) {
                    for (Path directory : stream) {
                        candidates.add(directory.resolve("bin").resolve(executable));
                    }
                } catch (IOException ignored) {
                    // ignore
                }
            }
            String programFilesX86 = System.getenv("ProgramFiles(x86)");
            if (programFilesX86 != null) {
                candidates.add(Path.of(programFilesX86).resolve("ffmpeg").resolve("bin").resolve(executable));
            }
            candidates.add(Path.of("C:/Program Files/ffmpeg-7.1.1/bin").resolve(executable));
            candidates.add(Path.of("C:/ffmpeg/bin").resolve(executable));
        } else {
            candidates.add(Path.of("/usr/bin").resolve(executable));
            candidates.add(Path.of("/usr/local/bin").resolve(executable));
            candidates.add(Path.of("/opt/ffmpeg/bin").resolve(executable));
        }

        return candidates;
    }

    private static Path safePath(String value) {
        try {
            return Path.of(value.trim());
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public static boolean isConcatList(Path file) {
        if (file == null) {
            return false;
        }
        String name = file.getFileName() == null ? "" : file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".ffconcat") || name.endsWith(".screenlist");
    }

    public static Path firstConcatEntry(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("ffconcat")) {
                    continue;
                }
                if (trimmed.startsWith("file ")) {
                    String value = trimmed.substring(5).trim();
                    if (value.length() >= 2 && ((value.startsWith("'") && value.endsWith("'"))
                            || (value.startsWith("\"") && value.endsWith("\"")))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    Path candidate = Path.of(value);
                    if (!candidate.isAbsolute()) {
                        Path parent = file.getParent();
                        if (parent != null) {
                            candidate = parent.resolve(candidate);
                        }
                    }
                    if (Files.isRegularFile(candidate)) {
                        return candidate.normalize();
                    }
                }
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return null;
    }

    /**
     * Video metadata returned by {@link #probe(Path)}.
     */
    public record VideoInfo(int width, int height, double fps, double durationSeconds) {

        public double aspectRatio() {
            return height <= 0 ? 16.0D / 9.0D : width / (double) height;
        }
    }
}
