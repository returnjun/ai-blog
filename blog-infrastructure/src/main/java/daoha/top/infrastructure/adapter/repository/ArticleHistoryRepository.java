package daoha.top.infrastructure.adapter.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.domain.content.adapter.repository.IArticleHistory;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.types.exception.SiteException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ArticleHistoryRepository implements IArticleHistory {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public ArticleHistoryRepository(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    static String encode(ObjectMapper json, Snapshot value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("无法保存文章快照", e); }
    }
    static Snapshot decode(ObjectMapper json, String raw) {
        try { return raw == null ? null : json.readValue(raw, Snapshot.class); }
        catch (JsonProcessingException e) { throw new IllegalStateException("无法读取文章快照", e); }
    }

    @Override public void archive(ManagedArticle old) {
        db.update("INSERT INTO article_revision(article_id,version,title,snapshot) VALUES (?,?,?,?)",
                old.id(), old.version(), old.content().title(), encode(json, Snapshot.of(old)));
    }

    private static final String OWNED = """
             FROM article_revision r JOIN article a ON r.article_id=a.id
             WHERE a.owner_id=? AND a.id=? AND a.deleted_at IS NULL
            """;

    @Override public List<Revision> revisions(long owner, long id, int before) {
        return db.query("SELECT r.version,r.title,r.saved_at" + OWNED + " AND r.version<? ORDER BY r.version DESC LIMIT 20",
                (rs, n) -> new Revision(rs.getInt(1), rs.getString(2),
                        rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC)), owner, id, before);
    }

    @Override public Snapshot read(long owner, long id, int version) {
        return db.query("SELECT r.snapshot" + OWNED + " AND r.version=?",
                (rs, n) -> decode(json, rs.getString(1)), owner, id, version).stream().findFirst()
                .orElseThrow(() -> SiteException.notFound("文章版本不存在"));
    }
}
