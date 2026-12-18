package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.studioai.StudioAiStore.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Read durable submissions, including legacy failures whose original command can be verified by its digest. */
final class StudioAiTaskRows {
    static final String EXPIRED = "上次处理已中断，未保存回复或发布；可手动重试。";
    private static final String SELECT = """
            SELECT t.conversation_id,t.request_id,t.state,t.model_id,t.task_action,t.task_article_type,t.task_attempt,
                   t.task_error,t.payload_digest,(t.state='RUNNING' AND t.expires_at<=UTC_TIMESTAMP(6)) AS expired,
                   COALESCE(t.task_queued_at,u.created_at) submitted_at,u.id user_id,a.id assistant_id,a.article_slug,
                   IF(t.task_action IS NULL,u.content,NULL) legacy_text,IF(t.task_action IS NULL,u.media_ids,NULL) legacy_media,
                   IF(t.task_action IS NULL,u.attachment_ids,NULL) legacy_files
            FROM studio_ai_turn t
            JOIN studio_ai_conversation c ON c.id=t.conversation_id
            JOIN studio_ai_message u ON u.conversation_id=t.conversation_id AND u.request_id=t.request_id AND u.role='user'
            LEFT JOIN studio_ai_message a ON a.conversation_id=t.conversation_id AND a.request_id=t.request_id AND a.role='assistant'
            WHERE c.owner_id=? AND c.id=?
            """;
    private final JdbcTemplate db;
    StudioAiTaskRows(JdbcTemplate db) { this.db=db; }

    Task one(long owner,long id,String key) {
        var rows=db.query(SELECT+" AND t.request_id=?",this::task,owner,id,key.getBytes(StandardCharsets.UTF_8));
        return rows.isEmpty()?null:rows.get(0);
    }
    List<Task> overview(long owner,long id) {
        return db.query(SELECT+"""
                AND (t.task_action IS NOT NULL OR t.state IN ('RUNNING','FAILED'))
                ORDER BY (t.state='QUEUED' OR (t.state='RUNNING' AND t.expires_at>UTC_TIMESTAMP(6))) DESC,
                         submitted_at DESC,u.id DESC
                """,this::task,owner,id).stream().filter(Objects::nonNull).toList();
    }

    private Task task(ResultSet rs,int ignored) throws SQLException {
        String action=rs.getString("task_action"), type=rs.getString("task_article_type");
        String state=rs.getBoolean("expired")?"FAILED":rs.getString("state");
        String error="FAILED".equals(state)?rs.getString("task_error"):null;
        if (action==null) {
            var media=ids(rs.getString("legacy_media")); var files=ids(rs.getString("legacy_files"));
            var digest=rs.getBytes("payload_digest"); String text=rs.getString("legacy_text");
            outer: for (String a : List.of("CHAT","PUBLISH","AUTO")) for(String t : "AUTO".equals(a)
                    ? java.util.Collections.<String>singletonList(null) : List.of("TECH","LIFE","DIARY")) {
                if (Arrays.equals(digest,StudioAiRepository.digest(text,media,files,a,t))) { action=a;type=t;break outer; }
            }
            if (action==null) return null;
        }
        if ("FAILED".equals(state) && error==null) error=rs.getBoolean("expired")?EXPIRED:"旧记录未保存具体失败原因。可手动重试。";
        int attempt=rs.getInt("task_attempt"); if (attempt==0) attempt=1;
        return new Task(rs.getLong("conversation_id"),new String(rs.getBytes("request_id"),StandardCharsets.UTF_8),
                state,action,type,rs.getString("model_id"),attempt,error,rs.getLong("user_id"),
                rs.getObject("assistant_id",Long.class),rs.getString("article_slug"),
                rs.getObject("submitted_at",LocalDateTime.class).toInstant(ZoneOffset.UTC));
    }
    static List<Long> ids(String json) { return json==null ? List.of() : List.copyOf(JSON.parseArray(json,Long.class)); }
}
