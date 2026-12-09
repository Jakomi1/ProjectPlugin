package de.jakomi1.project.screen;

import java.util.List;
import java.util.Locale;

/**
 * Supported media sources of a screen.
 */
public enum SourceType {
    RTMP("rtmp", List.of("rtmps")),
    MJPEG("mjpeg", List.of("mjpg")),
    VIDEO("video", List.of("local-video")),
    IMAGE("image", List.of("local-image")),
    URL_IMAGE("url-image", List.of("image-url", "remote-image")),
    GIF("gif", List.of()),
    WEB("web", List.of("browser", "url"));

    private final String id;
    private final List<String> aliases;

    SourceType(String id, List<String> aliases) {
        this.id = id;
        this.aliases = aliases;
    }

    public String id() {
        return id;
    }

    public boolean isRemote() {
        return this == RTMP || this == MJPEG || this == URL_IMAGE || this == WEB;
    }

    public boolean usesFfmpeg() {
        return this == RTMP || this == MJPEG || this == VIDEO || this == GIF;
    }

    public boolean loopsAtEnd() {
        return this == VIDEO || this == GIF;
    }

    public static SourceType parse(String value) {
        String normalized = value == null ? ""
                : value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (SourceType type : values()) {
            if (type.id.equals(normalized) || type.aliases.contains(normalized)) {
                return type;
            }
        }
        return null;
    }

    public static List<String> commandNames() {
        return java.util.Arrays.stream(values()).map(SourceType::id).toList();
    }
}
