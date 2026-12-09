package de.jakomi1.project.screen;

import java.nio.file.Path;

/**
 * Default decoder factory which uses ffmpeg for video, streams and GIFs and
 * {@link ImageMediaDecoder} for images.
 */
public final class FfmpegMediaDecoderFactory implements MediaDecoderFactory {

    private final Path dataFolder;

    public FfmpegMediaDecoderFactory(Path dataFolder) {
        this.dataFolder = dataFolder;
    }

    @Override
    public MediaDecoder create(MediaSource source) {
        if (source == null) {
            return null;
        }
        SourceType type = source.source().type();
        if (type == SourceType.WEB) {
            return new WebMediaDecoder(source);
        }
        if (type == SourceType.IMAGE || type == SourceType.URL_IMAGE) {
            return new ImageMediaDecoder(source, dataFolder);
        }
        if (type.usesFfmpeg()) {
            return new FfmpegMediaDecoder(source, dataFolder);
        }
        return null;
    }
}
