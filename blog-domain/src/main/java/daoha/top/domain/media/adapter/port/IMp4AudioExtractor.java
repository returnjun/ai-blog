package daoha.top.domain.media.adapter.port;

import java.io.InputStream;

public interface IMp4AudioExtractor {
    /** Return the first audio track as audio-only M4A. The caller closes the returned stream. */
    InputStream extract(InputStream video);
}
