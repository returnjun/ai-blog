package daoha.top.domain.media.model.entity;

import daoha.top.types.exception.SiteException;
import java.util.List;

/** Track order and display names belong to the playlist. Access is controlled by the media library. */
public record MusicPlaylist(long version, List<Track> tracks) {
    public record Track(long mediaId, String title, String artist) {
        public Track normalized() {
            if (mediaId < 1 || title == null || title.isBlank()) throw SiteException.invalid("请填写曲名");
            return new Track(mediaId, label(title), label(artist == null ? "" : artist));
        }

        private static String label(String text) {
            String value = text.strip();
            if (value.length() > 160 || value.chars().anyMatch(Character::isISOControl))
                throw SiteException.invalid("曲名和音乐人各限 160 字，请使用单行文字");
            return value;
        }
    }

    public record Source(long mediaId, String name, String visibility, String mime) {}
}
