package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.types.exception.SiteException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Repository
public class StudioAiRepository implements StudioAiStore {
    private static final String CONVERSATION = "SELECT id, title, updated_at FROM studio_ai_conversation WHERE owner_id = ?";
    private static final String MESSAGES = """
            SELECT id, role, content, media_ids, article_slug, created_at
            FROM studio_ai_message WHERE conversation_id = ?
            """;
    private static final RowMapper<Conversation> CONVERSATION_ROW = (rs, row) ->
            new Conversation(rs.getLong("id"), rs.getString("title"),
                    rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    private static final RowMapper<Message> MESSAGE_ROW = (rs, row) ->
            new Message(rs.getLong("id"), rs.getString("role"), rs.getString("content"),
                    JSON.parseArray(rs.getString("media_ids"), Long.class), rs.getString("article_slug"),
                    rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));

    private final JdbcTemplate db;
    private final StudioAiContentReader reader;

    public StudioAiRepository(JdbcTemplate db) {
        this.db = db;
        this.reader = new StudioAiContentReader(db);
    }

    @Override
    @Transactional
    public Conversation create(long owner) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var insert = connection.prepareStatement("INSERT INTO studio_ai_conversation (owner_id) VALUES (?)",
                    Statement.RETURN_GENERATED_KEYS);
            insert.setLong(1, owner);
            return insert;
        }, key);
        return get(owner, Objects.requireNonNull(key.getKey()).longValue());
    }

    @Override
    public List<Conversation> list(long owner) {
        return db.query(CONVERSATION + " ORDER BY updated_at DESC, id DESC", CONVERSATION_ROW, owner);
    }

    @Override
    public Conversation get(long owner, long id) {
        return conversation(owner, id, false);
    }

    private Conversation conversation(long owner, long id, boolean lock) {
        var rows = db.query(CONVERSATION + " AND id = ?" + (lock ? " FOR UPDATE" : ""), CONVERSATION_ROW, owner, id);
        if (rows.isEmpty()) throw SiteException.notFound("会话不存在");
        return rows.get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Message> history(long owner, long id) {
        get(owner, id);
        return db.query(MESSAGES + " ORDER BY id", MESSAGE_ROW, id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Message> history(long owner, long id, long afterMessageId, int limit) {
        if (afterMessageId < 0 || limit < 1 || limit > 100) throw SiteException.invalid("会话记录分页超出范围");
        get(owner, id);
        return db.query(MESSAGES + " AND id > ? ORDER BY id LIMIT ?", MESSAGE_ROW, id, afterMessageId, limit);
    }

    private record StoredTurn(byte[] digest, String state) {}

    @Override
    @Transactional(readOnly = true)
    public List<Message> recentCompleted(long owner, long id, int limit) {
        if (limit < 1 || limit > 100) throw SiteException.invalid("近期会话条数超出范围");
        get(owner, id);
        // An assistant row is only written when its turn commits as DONE. Select full pairs,
        // ordered by when the answer committed, even if a user retried an older failed turn.
        return db.query("""
                SELECT m.id, m.role, m.content, m.media_ids, m.article_slug, m.created_at
                FROM studio_ai_message m
                JOIN (
                    SELECT conversation_id, request_id, id AS answer_id FROM studio_ai_message
                    WHERE conversation_id = ? AND role = 'assistant' ORDER BY id DESC LIMIT ?
                ) completed USING (conversation_id, request_id)
                ORDER BY completed.answer_id, m.id
                """, MESSAGE_ROW, id, limit / 2);
    }

    @Override
    @Transactional(readOnly = true)
    public String searchMemory(long owner, long id, String query, int page) {
        get(owner, id);
        String keyword = query == null ? "" : query.strip();
        if (keyword.isEmpty() || keyword.codePointCount(0, keyword.length()) > 500)
            throw SiteException.invalid("请输入 1 至 500 个字符的会话检索词");
        if (page < 1) throw SiteException.invalid("页码从 1 开始");
        final int pageSize = 12;
        var rows = db.query("""
                SELECT id, role,
                    SUBSTRING(content, GREATEST(1, hit - 96), LEAST(96, hit - 1) + CHAR_LENGTH(?) + 96) AS snippet
                FROM (
                    SELECT m.id, m.role, m.content, LOCATE(?, m.content COLLATE utf8mb4_0900_ai_ci) AS hit
                    FROM studio_ai_message m JOIN studio_ai_turn t USING (conversation_id, request_id)
                    WHERE m.conversation_id = ? AND t.state = 'DONE'
                ) matches WHERE hit > 0 ORDER BY id LIMIT ? OFFSET ?
                """, (rs, n) -> {
            long messageId = rs.getLong("id");
            return Map.of("id", messageId, "role", rs.getString("role"),
                    "snippet", rs.getString("snippet"), "afterId", messageId - 1);
        }, keyword, keyword, id, pageSize + 1, ((long) page - 1) * pageSize);
        boolean more = rows.size() > pageSize;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("page", page);
        result.put("items", more ? rows.subList(0, pageSize) : rows);
        result.put("hasMore", more);
        if (more) result.put("nextPage", (long) page + 1);
        return JSON.toJSONString(result);
    }

    @Override
    @Transactional
    public Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, String action, String articleType) {
        if (requestId == null || requestId.isBlank() || requestId.codePointCount(0, requestId.length()) > 128)
            throw SiteException.invalid("请提供有效的消息请求标识");
        if (text == null) throw SiteException.invalid("消息正文缺失");
        var media = mediaIds == null ? List.<Long>of() : List.copyOf(mediaIds);
        byte[] digest = digest(text, media, action, articleType);
        byte[] key = requestId.getBytes(StandardCharsets.UTF_8);

        // Every state change takes the conversation lock first, including lease takeover.
        conversation(owner, id, true);
        var existing = db.query("""
                SELECT payload_digest, state FROM studio_ai_turn
                WHERE conversation_id = ? AND request_id = ? FOR UPDATE
                """, (rs, n) -> new StoredTurn(rs.getBytes(1), rs.getString(2)), id, key);
        if (!existing.isEmpty()) {
            var prior = existing.get(0);
            if (!Arrays.equals(prior.digest(), digest)) throw SiteException.conflict("这条请求标识已用于另一条消息");
            if ("DONE".equals(prior.state())) return new Turn("DONE", null);
        }
        var active = db.queryForList("""
                SELECT 1 FROM studio_ai_turn WHERE conversation_id = ? AND state = 'RUNNING'
                AND expires_at > UTC_TIMESTAMP(6) LIMIT 1 FOR UPDATE
                """, Integer.class, id);
        if (!active.isEmpty()) throw SiteException.conflict("此会话正在生成回复，请稍后重试");

        db.update("""
                UPDATE studio_ai_turn SET state = 'FAILED', lease = NULL, expires_at = NULL
                WHERE conversation_id = ? AND state = 'RUNNING'
                """, id);
        String lease = UUID.randomUUID().toString();
        if (existing.isEmpty()) {
            db.update("""
                    INSERT INTO studio_ai_turn (conversation_id, request_id, payload_digest, state, lease, expires_at)
                    VALUES (?, ?, ?, 'RUNNING', ?, UTC_TIMESTAMP(6) + INTERVAL 10 MINUTE)
                    """, id, key, digest, lease);
            String title = text.isBlank() ? "图片对话" : text.strip().replaceAll("\\s+", " ");
            db.update("""
                    UPDATE studio_ai_conversation SET
                       title = IF(EXISTS(SELECT 1 FROM studio_ai_message WHERE conversation_id = ?), title, LEFT(?, 60)),
                       updated_at = UTC_TIMESTAMP(6) WHERE id = ?
                    """, id, title, id);
            db.update("""
                    INSERT INTO studio_ai_message (conversation_id, request_id, role, content, media_ids)
                    VALUES (?, ?, 'user', ?, ?)
                    """, id, key, text, JSON.toJSONString(media));
        } else {
            db.update("""
                    UPDATE studio_ai_turn SET state = 'RUNNING', lease = ?, expires_at = UTC_TIMESTAMP(6) + INTERVAL 10 MINUTE
                    WHERE conversation_id = ? AND request_id = ?
                    """, lease, id, key);
        }
        return new Turn("STARTED", lease);
    }

    private static byte[] digest(String text, List<Long> mediaIds, String action, String articleType) {
        String payload = JSON.toJSONString(Arrays.asList(text, mediaIds, action, articleType));
        try {
            return MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    @Transactional
    public void finish(long owner, long id, String requestId, String lease, String text, String articleSlug) {
        conversation(owner, id, true);
        byte[] key = requestId.getBytes(StandardCharsets.UTF_8);
        int changed = db.update("""
                UPDATE studio_ai_turn SET state = 'DONE', lease = NULL, expires_at = NULL
                WHERE conversation_id = ? AND request_id = ? AND lease = ? AND state = 'RUNNING'
                AND expires_at > UTC_TIMESTAMP(6)
                """, id, key, lease);
        if (changed != 1) throw SiteException.conflict("此轮回复的处理权已过期，请重新提交");
        db.update("""
                INSERT INTO studio_ai_message (conversation_id, request_id, role, content, media_ids, article_slug)
                VALUES (?, ?, 'assistant', ?, JSON_ARRAY(), ?)
                """, id, key, text, articleSlug);
        db.update("UPDATE studio_ai_conversation SET updated_at = UTC_TIMESTAMP(6) WHERE id = ?", id);
    }

    @Override
    @Transactional
    public void fail(long owner, long id, String requestId, String lease) {
        conversation(owner, id, true);
        db.update("""
                UPDATE studio_ai_turn SET state = 'FAILED', lease = NULL, expires_at = NULL
                WHERE conversation_id = ? AND request_id = ? AND lease = ? AND state = 'RUNNING'
                """, id, requestId.getBytes(StandardCharsets.UTF_8), lease);
    }

    @Override public String searchArticles(long owner, String query, int page) {
        return reader.search(StudioAiContentReader.ARTICLES, owner, query, page);
    }
    @Override public String readArticle(long owner, long articleId, int offset) {
        return reader.read(StudioAiContentReader.ARTICLES, owner, articleId, offset);
    }
    @Override public String searchProjects(long owner, String query, int page) {
        return reader.search(StudioAiContentReader.PROJECTS, owner, query, page);
    }
    @Override public String readProject(long owner, long projectId, int offset) {
        return reader.read(StudioAiContentReader.PROJECTS, owner, projectId, offset);
    }
}
