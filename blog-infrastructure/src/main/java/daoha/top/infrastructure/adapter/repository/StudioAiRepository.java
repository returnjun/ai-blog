package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.domain.studioai.StudioAgent;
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
    private static final String MODEL_USES = """
            SELECT m.id AS reply_id, t.model_id AS used_model FROM studio_ai_conversation c
            JOIN studio_ai_message m ON m.conversation_id = c.id AND m.role = 'assistant'
            JOIN studio_ai_turn t ON t.conversation_id = m.conversation_id AND t.request_id = m.request_id
            WHERE c.owner_id = ? AND t.state = 'DONE' AND t.model_id REGEXP '[^[:space:]]'
            """;
    private static final String MESSAGES = """
            SELECT m.id, m.request_id, m.role, m.content, m.media_ids, m.attachment_ids, m.article_slug, m.created_at, t.model_id
            FROM studio_ai_message m JOIN studio_ai_turn t USING (conversation_id, request_id) WHERE m.conversation_id = ?
            """;
    private static final RowMapper<Conversation> CONVERSATION_ROW = (rs, row) ->
            new Conversation(rs.getLong("id"), rs.getString("title"),
                    rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    private static final RowMapper<Message> MESSAGE_ROW = (rs, row) ->
            new Message(rs.getLong("id"), rs.getString("role"), rs.getString("content"),
                    JSON.parseArray(rs.getString("media_ids"), Long.class), parseIds(rs.getString("attachment_ids")), rs.getString("article_slug"),
                    rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), rs.getString("model_id"), new String(rs.getBytes("request_id"), StandardCharsets.UTF_8));

    private static List<Long> parseIds(String json) {
        return json == null ? List.of() : List.copyOf(JSON.parseArray(json, Long.class));
    }

    private final JdbcTemplate db;
    private final StudioAiContentReader reader;
    private final StudioAiTaskRows taskRows;

    public StudioAiRepository(JdbcTemplate db) {
        this.db = db;
        this.reader = new StudioAiContentReader(db);
        this.taskRows = new StudioAiTaskRows(db);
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
    @Transactional
    public void deleteIdleConversation(long owner, long id) {
        // Serialize with acceptance, retries, attachment binding and publication on the same parent row.
        conversation(owner, id, true);
        ensureAvailable(id);
        // Preserve just one preference per owner. Removing an older conversation must never roll it back.
        db.update("""
                INSERT INTO studio_ai_model_preference (owner_id, last_reply_id, model_id)
                SELECT ?, reply_id, used_model FROM (
                """ + MODEL_USES + """
                    AND c.id=? ORDER BY m.id DESC LIMIT 1
                ) AS recent
                ON DUPLICATE KEY UPDATE
                    model_id=IF(recent.reply_id > last_reply_id, recent.used_model, model_id),
                    last_reply_id=GREATEST(last_reply_id, recent.reply_id)
                """, owner, owner, id);
        // The first request uses a route without a conversation id. A late resend must not publish twice.
        db.update("""
                INSERT INTO studio_ai_retired_request (owner_id, request_hash)
                SELECT owner_id, UNHEX(SHA2(initial_request_id, 256)) FROM studio_ai_conversation
                WHERE owner_id=? AND id=? AND initial_request_id IS NOT NULL
                """, owner, id);
        // Foreign keys cascade to turns, messages, private attachments and chunks, never articles or media.
        if (db.update("DELETE FROM studio_ai_conversation WHERE owner_id=? AND id=?", owner, id) != 1)
            throw SiteException.notFound("会话不存在");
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

    private record StoredTurn(byte[] digest, String state, String model, boolean background) {}

    @Override
    public String lastUsedModel(long owner) {
        return db.query("(" + MODEL_USES + """
                ORDER BY m.id DESC LIMIT 1)
                UNION ALL SELECT last_reply_id, model_id FROM studio_ai_model_preference WHERE owner_id=?
                ORDER BY reply_id DESC LIMIT 1
                """, rs -> rs.next() ? rs.getString(2) : null, owner, owner);
    }

    @Override
    @Transactional(readOnly = true)
    public String storedModel(long owner, long id, String requestId) {
        get(owner, id);
        var rows = db.query("SELECT model_id FROM studio_ai_turn WHERE conversation_id = ? AND request_id = ?",
                (rs, n) -> rs.getString(1), id, requestId.getBytes(StandardCharsets.UTF_8));
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Message> recentCompleted(long owner, long id, int limit) {
        if (limit < 1 || limit > 100) throw SiteException.invalid("近期会话条数超出范围");
        get(owner, id);
        // An assistant row is only written when its turn commits as DONE. Select full pairs,
        // ordered by when the answer committed, even if a user retried an older failed turn.
        return db.query("""
                SELECT m.id, m.request_id, m.role, m.content, m.media_ids, m.attachment_ids, m.article_slug, m.created_at, t.model_id
                FROM studio_ai_message m
                JOIN studio_ai_turn t USING (conversation_id, request_id)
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
                    SELECT m.id, m.request_id, m.role, m.content, LOCATE(?, m.content COLLATE utf8mb4_0900_ai_ci) AS hit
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
    public Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, String action, String articleType,
                      String requestedModel, String resolvedModel) {
        // This entry point also acquires the conversation lock and must start its own transaction when called directly.
        return begin(owner, id, requestId, text, mediaIds, List.of(), action, articleType, requestedModel, resolvedModel);
    }

    @Override
    @Transactional
    public Turn begin(long owner, long id, String requestId, String text, List<Long> mediaIds, List<Long> attachmentIds, String action, String articleType,
                      String requestedModel, String resolvedModel) {
        return accept(false,owner,id,requestId,text,mediaIds,attachmentIds,action,articleType,requestedModel,resolvedModel);
    }

    @Override @Transactional
    public Turn enqueue(long owner,long id,String requestId,String text,List<Long> mediaIds,List<Long> attachmentIds,
                        String action,String articleType,String requestedModel,String resolvedModel) {
        return accept(true,owner,id,requestId,text,mediaIds,attachmentIds,action,articleType,requestedModel,resolvedModel);
    }

    private Turn accept(boolean background,long owner,long id,String requestId,String text,List<Long> mediaIds,
                        List<Long> attachmentIds,String action,String articleType,String requestedModel,String resolvedModel) {
        if (requestId == null || requestId.isBlank() || requestId.codePointCount(0, requestId.length()) > 128)
            throw SiteException.invalid("请提供有效的消息请求标识");
        if (text == null) throw SiteException.invalid("消息正文缺失");
        var media = mediaIds == null ? List.<Long>of() : List.copyOf(mediaIds);
        var files = attachmentIds == null ? List.<Long>of() : List.copyOf(attachmentIds);
        byte[] digest = digest(text, media, files, action, articleType);
        byte[] key = requestId.getBytes(StandardCharsets.UTF_8);

        // Every state change takes the conversation lock first, including lease takeover.
        conversation(owner, id, true);
        var existing = db.query("""
                SELECT payload_digest, state, model_id, task_action FROM studio_ai_turn
                WHERE conversation_id = ? AND request_id = ? FOR UPDATE
                """, (rs, n) -> new StoredTurn(rs.getBytes(1), rs.getString(2), rs.getString(3), rs.getString(4) != null), id, key);
        String effective = resolvedModel;
        if (!existing.isEmpty()) {
            var prior = existing.get(0);
            if (!Arrays.equals(prior.digest(), digest)) throw SiteException.conflict("这条请求标识已用于另一条消息");
            if (requestedModel != null && !requestedModel.equals(prior.model()))
                throw SiteException.conflict("这条请求已绑定原模型，切换模型请发送新消息");
            if (background) {
                // Reposting is a read of the existing task, never an authorization to repeat a failed generation.
                return new Turn(prior.state(),null,prior.model());
            }
            if (prior.background() && !"DONE".equals(prior.state()))
                throw SiteException.conflict("请查看后台任务状态，失败后使用该任务的重试按钮");
            if ("DONE".equals(prior.state())) return new Turn("DONE", null, prior.model());
            if (prior.model() != null) effective = prior.model();
        }
        if (effective == null || effective.isBlank()) throw SiteException.invalid("缺少对话模型");
        ensureAvailable(id);
        String lease = background ? null : UUID.randomUUID().toString();
        if (existing.isEmpty()) {
            db.update("""
                    INSERT INTO studio_ai_turn (conversation_id, request_id, payload_digest, state, lease, expires_at, model_id,
                                               task_action,task_article_type,task_attempt,task_queued_at)
                    VALUES (?, ?, ?, ?, ?, IF(?,NULL,UTC_TIMESTAMP(6)+INTERVAL 10 MINUTE), ?, ?, ?, ?, IF(?,UTC_TIMESTAMP(6),NULL))
                    """, id,key,digest,background?"QUEUED":"RUNNING",lease,background,effective,
                    background?action:null,background?articleType:null,background?1:null,background);
            String title = text.isBlank() ? (files.isEmpty() ? "图片对话" : "附件对话") : text.strip().replaceAll("\\s+", " ");
            db.update("""
                    UPDATE studio_ai_conversation SET
                       title = IF(EXISTS(SELECT 1 FROM studio_ai_message WHERE conversation_id = ?), title, LEFT(?, 60)),
                       updated_at = UTC_TIMESTAMP(6) WHERE id = ?
                    """, id, title, id);
            db.update("""
                    INSERT INTO studio_ai_message (conversation_id, request_id, role, content, media_ids, attachment_ids)
                    VALUES (?, ?, 'user', ?, ?, ?)
                    """, id, key, text, JSON.toJSONString(media), JSON.toJSONString(files));
        } else {
            db.update("""
                    UPDATE studio_ai_turn SET state = 'RUNNING', lease = ?, expires_at = UTC_TIMESTAMP(6) + INTERVAL 10 MINUTE, model_id = ?, task_error=NULL
                    WHERE conversation_id = ? AND request_id = ?
                    """, lease, effective, id, key);
        }
        return new Turn(background ? "NEW" : "STARTED", lease, effective);
    }

    private void ensureAvailable(long id) {
        var active = db.queryForList("""
                SELECT 1 FROM studio_ai_turn WHERE conversation_id=? AND
                (state='QUEUED' OR (state='RUNNING' AND expires_at>UTC_TIMESTAMP(6))) LIMIT 1 FOR UPDATE
                """, Integer.class,id);
        if (!active.isEmpty()) throw SiteException.conflict("此会话已有待处理或正在生成的任务");
        db.update("""
                UPDATE studio_ai_turn SET state='FAILED',lease=NULL,expires_at=NULL,task_error=?
                WHERE conversation_id=? AND state='RUNNING' AND expires_at<=UTC_TIMESTAMP(6)
                """,StudioAiTaskRows.EXPIRED,id);
    }

    static byte[] digest(String text, List<Long> mediaIds, List<Long> files, String action, String articleType) {
        // Preserve pre-attachment request digests so that old DONE and failed turns remain replayable.
        String payload = JSON.toJSONString(files.isEmpty() ? Arrays.asList(text, mediaIds, action, articleType)
                : Arrays.asList(text, mediaIds, action, articleType, files));
        try {
            return MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    @Transactional
    public void finish(long owner, long id, String requestId, String lease, String text, String articleSlug) {
        finish(owner,id,requestId,lease,text,articleSlug,null);
    }

    @Override
    public StudioAgent.State agentState(long owner,long id,String requestId) {
        return db.query("""
                SELECT t.agent_state FROM studio_ai_turn t JOIN studio_ai_conversation c ON c.id=t.conversation_id
                WHERE c.owner_id=? AND t.conversation_id=? AND t.request_id=? AND t.state='DONE' AND t.agent_state IS NOT NULL
                """,rs -> rs.next() ? StudioAgent.State.read(rs.getString(1)) : null,
                owner,id,requestId.getBytes(StandardCharsets.UTF_8));
    }

    @Override @Transactional
    public void finish(long owner,long id,String requestId,String lease,String text,String articleSlug,StudioAgent.State state) {
        conversation(owner, id, true);
        byte[] key = requestId.getBytes(StandardCharsets.UTF_8);
        int changed = db.update("""
                UPDATE studio_ai_turn SET state = 'DONE', lease = NULL, expires_at = NULL, task_error=NULL, agent_state=?
                WHERE conversation_id = ? AND request_id = ? AND lease = ? AND state = 'RUNNING'
                AND expires_at > UTC_TIMESTAMP(6)
                """, state==null?null:state.json(),id, key, lease);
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
        fail(owner,id,requestId,lease,null);
    }

    @Override @Transactional
    public void fail(long owner,long id,String requestId,String lease,String error) {
        conversation(owner, id, true);
        db.update("""
                UPDATE studio_ai_turn SET state = 'FAILED', lease = NULL, expires_at = NULL, task_error=?
                WHERE conversation_id = ? AND request_id = ? AND lease = ? AND state = 'RUNNING'
                """, error, id, requestId.getBytes(StandardCharsets.UTF_8), lease);
    }

    @Override public Long initialId(long owner,String key) {
        var ids=db.queryForList("SELECT id FROM studio_ai_conversation WHERE owner_id=? AND initial_request_id=?",
                Long.class,owner,key.getBytes(StandardCharsets.UTF_8));
        return ids.isEmpty()?null:ids.get(0);
    }

    @Override @Transactional
    public long initialConversation(long owner,String key) {
        byte[] bytes=key.getBytes(StandardCharsets.UTF_8);
        db.update("""
                INSERT INTO studio_ai_conversation(owner_id,initial_request_id) VALUES (?,?)
                ON DUPLICATE KEY UPDATE id=id
                """,owner,bytes);
        long id = Objects.requireNonNull(db.queryForObject("""
                SELECT id FROM studio_ai_conversation WHERE owner_id=? AND initial_request_id=? FOR UPDATE
                """,Long.class,owner,bytes));
        // Check after acquiring the unique first-request lock, including when a concurrent delete won.
        boolean retired = db.query("""
                SELECT 1 FROM studio_ai_retired_request WHERE owner_id=? AND request_hash=UNHEX(SHA2(?,256)) FOR SHARE
                """, rs -> { return rs.next(); }, owner, bytes);
        if (retired) throw SiteException.conflict("这次请求所属的对话已删除，请新建对话");
        return id;
    }

    @Override public Task task(long owner,long id,String key) {
        Task t=taskRows.one(owner,id,key);
        if(t==null) throw SiteException.notFound("未找到可核实的任务");
        return t;
    }

    @Override public List<Task> tasks(long owner,long id) { return taskRows.overview(owner,id); }

    @Override @Transactional
    public Task retry(long owner,long id,String key,int attempt,String fallbackModel) {
        conversation(owner,id,true);
        Task t=task(owner,id,key);
        if(attempt<1 || attempt>t.attempt()) throw SiteException.invalid("重试次数无效");
        if(attempt<t.attempt()) return t;
        if(!"FAILED".equals(t.state())) throw SiteException.conflict("只有失败的任务可以手动重试");
        ensureAvailable(id);
        String model=t.model()==null?fallbackModel:t.model();
        if(model==null) throw SiteException.invalid("缺少可用模型");
        int changed=db.update("""
                UPDATE studio_ai_turn SET state='QUEUED',task_action=?,task_article_type=?,task_attempt=?,task_queued_at=UTC_TIMESTAMP(6),
                    task_error=NULL,lease=NULL,expires_at=NULL,model_id=?
                WHERE conversation_id=? AND request_id=? AND state='FAILED'
                """,t.action(),t.articleType(),t.attempt()+1,model,id,key.getBytes(StandardCharsets.UTF_8));
        if(changed!=1) throw SiteException.conflict("任务状态已变化，请刷新状态");
        db.update("UPDATE studio_ai_conversation SET updated_at=UTC_TIMESTAMP(6) WHERE id=?",id);
        return task(owner,id,key);
    }

    @Override public List<Candidate> candidates(int limit) {
        return db.query("""
                SELECT c.owner_id,c.id,t.request_id FROM studio_ai_turn t JOIN studio_ai_conversation c ON c.id=t.conversation_id
                WHERE t.task_action IS NOT NULL AND (t.state='QUEUED' OR (t.state='RUNNING' AND t.expires_at<=UTC_TIMESTAMP(6)))
                ORDER BY t.task_queued_at,c.id LIMIT ?
                """,(rs,n)-> new Candidate(rs.getLong(1),rs.getLong(2),new String(rs.getBytes(3),StandardCharsets.UTF_8)),limit);
    }

    @Override @Transactional
    public Work claim(Candidate candidate) {
        long owner=candidate.owner(), id=candidate.conversationId();
        byte[] key=candidate.requestId().getBytes(StandardCharsets.UTF_8);
        conversation(owner,id,true);
        // A crashed worker may already have contacted the gateway. Do not send the same paid generation again.
        if(db.update("""
                UPDATE studio_ai_turn SET state='FAILED',task_error=?,lease=NULL,expires_at=NULL
                WHERE conversation_id=? AND request_id=? AND task_action IS NOT NULL AND state='RUNNING' AND expires_at<=UTC_TIMESTAMP(6)
                """,StudioAiTaskRows.EXPIRED,id,key)>0) return null;
        String lease=UUID.randomUUID().toString();
        if(db.update("""
                UPDATE studio_ai_turn SET state='RUNNING',lease=?,expires_at=UTC_TIMESTAMP(6)+INTERVAL 10 MINUTE
                WHERE conversation_id=? AND request_id=? AND task_action IS NOT NULL AND state='QUEUED'
                """,lease,id,key)!=1) return null;
        return db.queryForObject("""
                SELECT u.content,u.media_ids,u.attachment_ids,t.task_action,t.task_article_type,t.model_id
                FROM studio_ai_turn t JOIN studio_ai_message u USING(conversation_id,request_id)
                WHERE t.conversation_id=? AND t.request_id=? AND u.role='user'
                """,(rs,n)->new Work(owner,id,candidate.requestId(),rs.getString(1),StudioAiTaskRows.ids(rs.getString(2)),
                    StudioAiTaskRows.ids(rs.getString(3)),rs.getString(4),rs.getString(5),rs.getString(6),lease),id,key);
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
    @Override public String searchCatalogTools(long owner, String query, int page) {
        return reader.search(StudioAiContentReader.TOOLS, owner, query, page);
    }
    @Override public String readCatalogTool(long owner, long toolId, int offset) {
        return reader.read(StudioAiContentReader.TOOLS, owner, toolId, offset);
    }
}
