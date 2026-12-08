package de.jakomi1.project.screen;

/**
 * Creates the decoder which matches a media source type.
 */
public interface MediaDecoderFactory {

    /**
     * @param source the source which should be decoded
     * @return a decoder, or {@code null} if the source type is not supported
     */
    MediaDecoder create(MediaSource source);
}
