package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAiAttachments;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The test controls when real queued work is claimed, without making an external generation request. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "personal-site.ai.tasks.worker-enabled=false")
class StudioAiDeletionHttpIT {
    private static final String BASE = "/api/v1/admin/ai";
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired StudioAiStore store;
    @Autowired StudioAiAttachments files;
    @Autowired ArticleManagementService articles;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;

    private ResponseEntity<JsonNode> delete(HttpHeaders headers, long id) {
        return http.exchange(BASE + "/conversations/" + id, HttpMethod.DELETE, new HttpEntity<>(headers), JsonNode.class);
    }

    private int count(String sql, long id) {
        return db.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class, id);
    }

    @Test void onlyOwnerCanDeleteIdleHistoryAndLateRequestsCannotPublishAgain() {
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            String key = UUID.randomUUID().toString(), slug = "deletion-" + key;
            try {
                long keep = store.create(owner).id();
                var file = files.upload(owner, "notes.txt", new ByteArrayInputStream(new byte[262145]));
                var submission = new HttpEntity<>(Map.of("requestId", key, "action", "PUBLISH", "articleType", "TECH",
                        "content", "保留文章", "attachmentIds", List.of(file.id())), author.headers());
                var accepted = http.postForEntity(BASE + "/tasks", submission, JsonNode.class);
                assertEquals(202, accepted.getStatusCode().value());
                long id = accepted.getBody().path("data").path("conversationId").asLong();
                assertTrue(id > 0);
                assertEquals(401, delete(AdminHttpFixture.writeHeaders(), id).getStatusCode().value());
                var unsafe = author.headers();
                unsafe.remove("X-Blog-Request");
                assertEquals(403, delete(unsafe, id).getStatusCode().value());
                assertEquals(404, delete(other.headers(), id).getStatusCode().value());
                assertEquals(409, delete(author.headers(), id).getStatusCode().value());
                var work = store.claim(new StudioAiStore.Candidate(owner, id, key));
                assertNotNull(work);
                assertEquals(409, delete(author.headers(), id).getStatusCode().value());
                transactions.executeWithoutResult(tx -> {
                    store.finish(owner, id, key, work.lease(), "已发布", slug);
                    var draft = articles.create(owner, new ArticleContent(slug, "TECH", "保留文章", null, "正文",
                            null, null, List.of(), "PUBLIC", null, null));
                    articles.transition(owner, draft.id(), draft.version(), PublicationAction.PUBLISH);
                });
                assertEquals(2, count("studio_ai_message WHERE conversation_id=?", id));
                assertEquals(2, count("studio_ai_attachment_chunk WHERE attachment_id=?", file.id()));
                var removed = delete(author.headers(), id);
                assertEquals(200, removed.getStatusCode().value());
                assertEquals("0000", removed.getBody().path("code").asText());
                assertEquals(404, delete(author.headers(), id).getStatusCode().value());
                for (String path : List.of("/conversations/" + id, "/tasks/" + key, "/conversations/" + id + "/tasks/" + key,
                        "/attachments/" + file.id() + "/download")) {
                    assertEquals(404, http.exchange(BASE + path, HttpMethod.GET, new HttpEntity<>(author.headers()),
                            byte[].class).getStatusCode().value(), path);
                }
                assertEquals(409, http.postForEntity(BASE + "/tasks", submission, JsonNode.class).getStatusCode().value());
                assertEquals(List.of(keep), store.list(owner).stream().map(StudioAiStore.Conversation::id).toList());
                assertEquals(0, count("studio_ai_turn WHERE conversation_id=?", id));
                assertEquals(0, count("studio_ai_message WHERE conversation_id=?", id));
                assertEquals(0, count("studio_ai_attachment WHERE conversation_id=?", id));
                assertEquals(0, count("studio_ai_attachment_chunk WHERE attachment_id=?", file.id()));
                assertEquals(1, count("studio_ai_retired_request WHERE owner_id=?", owner));
                assertEquals(1, count("article WHERE owner_id=? AND status='PUBLISHED'", owner));
            } finally {
                db.update("DELETE FROM article WHERE owner_id=? AND slug=?", owner, slug);
                db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", owner);
            }
        }
    }

    @Test void deletingHistoryPreservesTheOwnerPreferenceUntilANewerReply() {
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            try {
                long first = completed(owner, "alpha");
                long second = completed(owner, "beta");
                assertEquals(200, delete(author.headers(), second).getStatusCode().value());
                assertEquals("beta", store.lastUsedModel(owner));
                assertEquals(200, delete(author.headers(), first).getStatusCode().value());
                assertEquals("beta", store.lastUsedModel(owner));
                assertNull(store.lastUsedModel(other.id()));
                long latest = completed(owner, "gamma");
                assertEquals("gamma", store.lastUsedModel(owner));
                assertEquals(200, delete(author.headers(), latest).getStatusCode().value());
                assertEquals("gamma", store.lastUsedModel(owner));
                assertEquals(1, count("studio_ai_model_preference WHERE owner_id=?", owner));
            } finally {
                db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", owner);
            }
        }
    }

    private long completed(long owner, String model) {
        long id = store.create(owner).id();
        String key = UUID.randomUUID().toString();
        var turn = store.begin(owner, id, key, "整理思路", List.of(), "CHAT", "TECH", null, model);
        store.finish(owner, id, key, turn.lease(), "整理完毕", null);
        return id;
    }

    @Test void emptyFailedAndExpiredConversationsCanBeRemoved() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            try {
                assertEquals(200, delete(author.headers(), store.create(owner).id()).getStatusCode().value());
                for (boolean expired : List.of(false, true)) {
                    long id = store.create(owner).id();
                    String key = UUID.randomUUID().toString();
                    var turn = store.begin(owner, id, key, "写作", List.of(), "CHAT", "TECH", null, "gpt-4o");
                    if (expired) db.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP()-INTERVAL 1 MINUTE WHERE conversation_id=?", id);
                    else store.fail(owner, id, key, turn.lease());
                    assertEquals(200, delete(author.headers(), id).getStatusCode().value());
                }
                assertTrue(store.list(owner).isEmpty());
                assertEquals(0, count("studio_ai_retired_request WHERE owner_id=?", owner));
            } finally {
                db.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", owner);
            }
        }
    }
}
