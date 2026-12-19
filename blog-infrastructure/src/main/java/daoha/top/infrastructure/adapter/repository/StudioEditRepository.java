package daoha.top.infrastructure.adapter.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import daoha.top.domain.studioai.StudioEditStore;
import daoha.top.types.exception.SiteException;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class StudioEditRepository implements StudioEditStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public StudioEditRepository(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }
    @Override public long create(long owner, Long conversation, String request, String operation,
                                 Long article, Integer version, Snapshot proposal) {
        var key = new GeneratedKeyHolder();
        db.update(conn -> {
            var p = conn.prepareStatement("""
                    INSERT INTO studio_article_review(owner_id,conversation_id,request_id,operation,article_id,base_version,proposed)
                    VALUES(?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            p.setLong(1, owner);
            p.setObject(2, conversation);
            p.setBytes(3, request == null ? null : request.getBytes(StandardCharsets.UTF_8));
            p.setString(4, operation);
            p.setObject(5, article);
            p.setObject(6, version);
            p.setString(7, ArticleHistoryRepository.encode(json, proposal));
            return p;
        },key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    private static final String TICKET = """
            SELECT id,request_id,operation,state,article_id,COALESCE(result_version,base_version) AS version
            """;
    private Ticket ticket(ResultSet rs) throws SQLException {
        return new Ticket(rs.getLong("id"), rs.getString("request_id"), rs.getString("operation"),
                rs.getString("state"), rs.getObject("article_id", Long.class), rs.getObject("version", Integer.class));
    }
    @Override public Review get(long owner, long id, boolean lock) {
        return db.query(TICKET + ",proposed FROM studio_article_review WHERE owner_id=? AND id=?" + (lock ? " FOR UPDATE" : ""),
                (rs,n) -> new Review(ticket(rs), ArticleHistoryRepository.decode(json,rs.getString("proposed"))),
                owner, id).stream().findFirst().orElseThrow(() -> SiteException.notFound("没有找到这次改稿"));
    }
    @Override public List<Ticket> byConversation(long owner, long conversation) {
        return db.query(TICKET + " FROM studio_article_review WHERE owner_id=? AND conversation_id=?",
                (rs,n) -> ticket(rs), owner, conversation);
    }
    @Override public void finish(long owner, long id, Long article, Integer version) {
        if (db.update("""
                UPDATE studio_article_review SET state=?, proposed=NULL, article_id=COALESCE(?,article_id), result_version=?
                WHERE owner_id=? AND id=? AND state='PENDING'
                """, version == null ? "DISMISSED" : "APPLIED", article, version, owner, id) != 1)
            throw SiteException.conflict("改稿已经处理，请刷新");
    }
    @Override public List<Picture> pictures(long owner, String query, int page) {
        if (page < 1 || query == null || query.length() > 200) throw SiteException.invalid("请检查图片关键词和页码");
        return db.query("""
                SELECT id,original_name,visibility FROM media_asset
                WHERE owner_id=? AND status='READY' AND mime_type IN ('image/jpeg','image/png','image/gif','image/webp')
                AND LOCATE(LOWER(?),LOWER(original_name))>0 ORDER BY id DESC LIMIT 12 OFFSET ?
                """,(rs,n) -> new Picture(rs.getLong(1),rs.getString(2),rs.getString(3)),
                owner,query.strip(),(page-1L)*12);
    }
    @Override public void expire() {
        db.update("DELETE FROM studio_article_review WHERE conversation_id IS NULL AND created_at < UTC_TIMESTAMP() - INTERVAL 1 DAY");
        db.update("""
                UPDATE studio_article_review SET state='DISMISSED', proposed=NULL
                WHERE state='PENDING' AND created_at < UTC_TIMESTAMP() - INTERVAL 7 DAY
                """);
    }
}
