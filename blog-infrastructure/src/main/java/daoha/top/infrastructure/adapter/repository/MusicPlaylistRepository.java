package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.media.adapter.repository.IMusicPlaylistRepository;
import daoha.top.domain.media.model.entity.MusicPlaylist;
import daoha.top.domain.media.model.entity.MusicPlaylist.Source;
import daoha.top.domain.media.model.entity.MusicPlaylist.Track;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.types.exception.SiteException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class MusicPlaylistRepository implements IMusicPlaylistRepository {
    private static final String PREFIX = "music.playlist.";
    private final ISiteSettingDao settings;
    private final JdbcTemplate db;

    public MusicPlaylistRepository(ISiteSettingDao settings, JdbcTemplate db) {
        this.settings = settings;
        this.db = db;
    }

    @Override
    public MusicPlaylist playlist(long owner) {
        var row = settings.findByKey(PREFIX + owner);
        return row == null ? new MusicPlaylist(0, List.of()) : JSON.parseObject(row.getSettingValue(), MusicPlaylist.class);
    }

    @Override
    public List<Source> sources(long owner) {
        return db.query("""
                SELECT id, original_name, visibility, mime_type FROM media_asset
                WHERE owner_id = ? AND status = 'READY' AND (mime_type LIKE 'audio/%' OR mime_type = 'video/mp4')
                ORDER BY id DESC
                """, (rs, i) -> new Source(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)), owner);
    }

    @Override
    public List<Track> publicTracks() {
        // Recheck the current media permissions even when the editor changes visibility outside the playlist.
        return db.query("""
                SELECT m.id, song.title, song.artist
                FROM site_setting s
                JOIN JSON_TABLE(s.setting_value, '$.tracks[*]' COLUMNS (
                    sort_index FOR ORDINALITY, media_id BIGINT PATH '$.mediaId',
                    title VARCHAR(160) PATH '$.title', artist VARCHAR(160) PATH '$.artist'
                )) AS song ON TRUE
                JOIN media_asset m ON m.id = song.media_id AND s.setting_key = CONCAT(?, m.owner_id)
                WHERE s.setting_key LIKE 'music.playlist.%' AND m.status = 'READY'
                  AND m.visibility = 'PUBLIC' AND m.mime_type LIKE 'audio/%'
                ORDER BY m.owner_id, song.sort_index
                """, (rs, i) -> new Track(rs.getLong(1), rs.getString(2), rs.getString(3)), PREFIX);
    }

    @Override
    public void save(long owner, MusicPlaylist next) {
        String key = PREFIX + owner;
        String value = JSON.toJSONString(next);
        String conflict = "歌单已在其他页面修改，请重新读取后再保存";
        if (next.version() == 1) {
            try {
                db.update("INSERT INTO site_setting (setting_key, setting_value) VALUES (?, CAST(? AS JSON))", key, value);
            } catch (DuplicateKeyException concurrentInsert) {
                throw SiteException.conflict(conflict);
            }
        } else if (db.update("""
                UPDATE site_setting SET setting_value = CAST(? AS JSON)
                WHERE setting_key = ? AND setting_value->'$.version' = ?
                """, value, key, next.version() - 1) != 1) {
            throw SiteException.conflict(conflict);
        }
    }
}
