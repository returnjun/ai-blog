package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.media.adapter.repository.IPhotoAlbumRepository;
import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.model.entity.PhotoAlbum.Header;
import daoha.top.domain.media.model.entity.PhotoAlbum.Photo;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.types.exception.SiteException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class PhotoAlbumRepository implements IPhotoAlbumRepository {
    private static final String HEADERS = """
            SELECT a.id, a.title, a.description, a.visibility, a.updated_at, a.version,
                (SELECT COUNT(*) FROM photo_album_item p WHERE p.album_id = a.id) AS photo_count,
                (SELECT p.media_id FROM photo_album_item p WHERE p.album_id = a.id AND p.is_cover = TRUE) AS cover_id
            FROM photo_album a
            """;
    private static final String LATEST = " ORDER BY a.updated_at DESC, a.id DESC";
    private static final RowMapper<Header> HEADER = (rs, n) -> new Header(
            rs.getLong("id"), rs.getString("title"), rs.getString("description"), rs.getString("visibility"),
            rs.getObject("cover_id", Long.class), rs.getInt("photo_count"),
            rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getLong("version"));
    private final JdbcTemplate db;

    public PhotoAlbumRepository(JdbcTemplate db) { this.db = db; }

    @Override public List<Header> publicList() {
        return db.query(HEADERS + " WHERE a.visibility = 'PUBLIC'" + LATEST, HEADER);
    }
    @Override public List<Header> ownedList(long owner) {
        return db.query(HEADERS + " WHERE a.owner_id = ?" + LATEST, HEADER, owner);
    }
    @Override public Optional<PhotoAlbum> published(long id) {
        return db.query(HEADERS + " WHERE a.id = ? AND a.visibility = 'PUBLIC'", HEADER, id)
                .stream().findFirst().map(this::detail);
    }
    @Override public Optional<PhotoAlbum> owned(long owner, long id) {
        return db.query(HEADERS + " WHERE a.id = ? AND a.owner_id = ?", HEADER, id, owner)
                .stream().findFirst().map(this::detail);
    }
    private PhotoAlbum detail(Header header) {
        var photos = db.query("SELECT media_id, caption FROM photo_album_item WHERE album_id = ? ORDER BY ordinal",
                (rs, i) -> new Photo(rs.getLong("media_id"), rs.getString("caption")), header.id());
        return new PhotoAlbum(header, List.copyOf(photos));
    }

    @Override public Optional<File> publicPhoto(long albumId, long mediaId) {
        // 只按当前访问的公开相册授权，不将站主身份借给访客，也不依赖媒体的独立公开权限。
        return db.query("""
                SELECT m.mime_type, m.size_bytes, m.storage_provider, m.bucket, m.object_key
                FROM photo_album a JOIN photo_album_item p ON p.album_id = a.id
                JOIN media_asset m ON m.id = p.media_id AND m.owner_id = a.owner_id
                WHERE a.id = ? AND p.media_id = ? AND a.visibility = 'PUBLIC' AND m.status = 'READY'
                """, (rs, n) -> new File(rs.getString("mime_type"), rs.getLong("size_bytes"),
                new StorageLocation(rs.getString("storage_provider"), rs.getString("bucket"), rs.getString("object_key"))),
                albumId, mediaId).stream().findFirst();
    }
    @Override public long create(long owner, PhotoAlbum.Edit edit) {
        var keys = new GeneratedKeyHolder();
        db.update(connection -> {
            var stmt = connection.prepareStatement("""
                    INSERT INTO photo_album(owner_id, title, description, visibility) VALUES (?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            stmt.setLong(1, owner);
            stmt.setString(2, edit.title());
            stmt.setString(3, edit.description());
            stmt.setString(4, edit.visibility());
            return stmt;
        }, keys);
        long id = Objects.requireNonNull(keys.getKey()).longValue();
        addPhotos(id, edit);
        return id;
    }
    @Override public void replace(long owner, long id, PhotoAlbum.Edit edit) {
        int count = db.update("""
                UPDATE photo_album SET title = ?, description = ?, visibility = ?,
                    version = version + 1, updated_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND owner_id = ? AND version = ?
                """, edit.title(), edit.description(), edit.visibility(), id, owner, edit.version());
        if (count != 1) throw conflict();
        db.update("DELETE FROM photo_album_item WHERE album_id = ?", id);
        addPhotos(id, edit);
    }
    private void addPhotos(long id, PhotoAlbum.Edit edit) {
        if (edit.photos().isEmpty()) return;
        db.batchUpdate("""
                INSERT INTO photo_album_item(album_id, media_id, ordinal, caption, is_cover) VALUES (?, ?, ?, ?, ?)
                """, java.util.stream.IntStream.range(0, edit.photos().size()).mapToObj(n -> {
            var photo = edit.photos().get(n);
            return new Object[]{id, photo.mediaId(), n, photo.caption(), Objects.equals(photo.mediaId(), edit.coverMediaId())};
        }).toList());
    }
    @Override public void remove(long owner, long id, long version) {
        if (db.update("DELETE FROM photo_album WHERE id = ? AND owner_id = ? AND version = ?", id, owner, version) != 1)
            throw conflict();
    }
    private static SiteException conflict() {
        return SiteException.conflict("相册已被修改或删除，请刷新后再操作");
    }
}
