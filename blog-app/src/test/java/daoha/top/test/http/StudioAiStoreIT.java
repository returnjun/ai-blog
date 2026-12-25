package daoha.top.test.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioAiStoreIT {
    @Autowired private StudioAiStore store;
    @Autowired private ArticleManagementService articles;
    @Autowired private IAdminUserDao admins;
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private ObjectMapper json;

    private StudioAiStore.Turn begin(long owner, long conversation, String key) {
        return store.begin(owner, conversation, key, "写作请求 " + key, List.of(), "CHAT", null, null, "gpt-4o");
    }

    @Test
    void retryKeepsTheOriginalGatewayModelAndHistoryDoesNotGuessLegacyModels() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            long id = store.create(owner).id();
            try {
                var first = store.begin(owner, id, "A", "问题", List.of(), "CHAT", "TECH", null, "gpt-4o");
                assertEquals("gpt-4o", first.model());
                store.fail(owner, id, "A", first.lease());
                assertEquals(SiteException.Kind.CONFLICT, assertThrows(SiteException.class, () ->
                        store.begin(owner, id, "A", "问题", List.of(), "CHAT", "TECH", "gpt-4o-mini", "gpt-4o-mini")).kind());
                var retry = store.begin(owner, id, "A", "问题", List.of(), "CHAT", "TECH", null, "gpt-4o-mini");
                assertEquals("gpt-4o", retry.model());
                store.finish(owner, id, "A", retry.lease(), "回答", null);
                var second = store.begin(owner, id, "B", "追问", List.of(), "CHAT", "TECH", "gpt-4o-mini", "gpt-4o-mini");
                store.finish(owner, id, "B", second.lease(), "第二次回答", null);
                assertEquals(List.of("gpt-4o","gpt-4o","gpt-4o-mini","gpt-4o-mini"),
                        store.history(owner,id).stream().map(StudioAiStore.Message::model).toList());
                assertEquals("gpt-4o-mini", store.storedModel(owner, id, "B"));
                jdbc.update("UPDATE studio_ai_turn SET model_id=NULL WHERE conversation_id=? AND request_id='A'", id);
                assertNull(store.history(owner,id).get(0).model());
                assertNull(store.begin(owner, id, "A", "问题", List.of(), "CHAT", "TECH", null, "gpt-4o-mini").model());
            } finally {
                jdbc.update("DELETE FROM studio_ai_conversation WHERE id=? AND owner_id=?", id, owner);
            }
        }
    }

    @Test
    void competingRequestsStartExactlyOnceAndCompletedPayloadReplaysWithoutAppending() throws Exception {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            long id = store.create(owner).id();
            var pool = Executors.newFixedThreadPool(2);
            try {
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                record Winner(String key, String lease) {}
                var futures = new ArrayList<Future<Winner>>();
                for (String key : List.of("first", "second")) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                        try {
                            var turn = begin(owner, id, key);
                            assertEquals("STARTED", turn.state());
                            return new Winner(key, turn.lease());
                        } catch (SiteException ex) {
                            assertEquals(SiteException.Kind.CONFLICT, ex.kind());
                            return null;
                        }
                    }));
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();
                var wins = new ArrayList<Winner>();
                for (var future : futures) {
                    var winner = future.get(10, TimeUnit.SECONDS);
                    if (winner != null) wins.add(winner);
                }
                assertEquals(1, wins.size());
                var won = wins.get(0);
                assertEquals(1, store.history(owner, id).size());
                assertTrue(store.recentCompleted(owner, id, 10).isEmpty());
                store.finish(owner, id, won.key(), won.lease(), "已回答", null);
                assertEquals("DONE", begin(owner, id, won.key()).state());
                assertEquals(SiteException.Kind.CONFLICT, assertThrows(SiteException.class, () ->
                        store.begin(owner, id, won.key(), "其他内容", List.of(), "CHAT", null, null, "gpt-4o")).kind());
                var history = store.history(owner, id);
                assertEquals(List.of("user", "assistant"), history.stream().map(StudioAiStore.Message::role).toList());
                assertEquals(history, store.recentCompleted(owner, id, 3));
                assertEquals(List.of(history.get(1)), store.history(owner, id, history.get(0).id(), 1));
                assertEquals("写作请求 " + won.key(), store.get(owner, id).title());
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
                jdbc.update("DELETE FROM studio_ai_conversation WHERE id=? AND owner_id=?", id, owner);
            }
        }
    }

    @Test
    void retryAfterAnotherCompletedTurnKeepsModelQuestionAndAnswerPairsTogether() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            long id = store.create(owner).id();
            try {
                var firstA = begin(owner, id, "A");
                store.fail(owner, id, "A", firstA.lease());
                var b = begin(owner, id, "B");
                store.finish(owner, id, "B", b.lease(), "回答 B", null);
                var retryA = begin(owner, id, "A");
                store.finish(owner, id, "A", retryA.lease(), "回答 A", null);

                assertEquals(List.of("写作请求 A", "写作请求 B", "回答 B", "回答 A"),
                        store.history(owner, id).stream().map(StudioAiStore.Message::content).toList());
                assertEquals(List.of("写作请求 B", "回答 B", "写作请求 A", "回答 A"),
                        store.recentCompleted(owner, id, 4).stream().map(StudioAiStore.Message::content).toList());
                assertEquals(List.of("写作请求 A", "回答 A"),
                        store.recentCompleted(owner, id, 3).stream().map(StudioAiStore.Message::content).toList());
            } finally {
                jdbc.update("DELETE FROM studio_ai_conversation WHERE owner_id=? AND id=?", owner, id);
            }
        }
    }

    @Test
    void searchMemoryPagesCompletedMessagesWithinOneOwnedConversation() throws Exception {
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            long id = store.create(owner).id();
            String keyWord = "关键🌞词";
            try {
                String longText = "前".repeat(140) + keyWord + "后".repeat(140);
                for (int i = 0; i < 7; i++) {
                    String key = "done-" + i;
                    var active = store.begin(owner, id, key, longText, List.of(), "CHAT", null, null, "gpt-4o");
                    store.finish(owner, id, key, active.lease(), keyWord + "的回答" + i, null);
                }
                var failed = store.begin(owner, id, "failed", keyWord, List.of(), "CHAT", null, null, "gpt-4o");
                store.fail(owner, id, "failed", failed.lease());
                store.begin(owner, id, "running", keyWord, List.of(), "CHAT", null, null, "gpt-4o");
                long second = store.create(owner).id();
                assertTrue(json.readTree(store.searchMemory(owner, second, keyWord, 1)).path("items").isEmpty());
                var independent = store.begin(owner, second, "separate", keyWord, List.of(), "CHAT", null, null, "gpt-4o");
                store.finish(owner, second, "separate", independent.lease(), "独立会话", null);
                assertEquals(SiteException.Kind.NOT_FOUND, assertThrows(SiteException.class, () ->
                        store.searchMemory(other.id(), id, keyWord, 1)).kind());

                var first = json.readTree(store.searchMemory(owner, id, keyWord, 1));
                assertEquals(12, first.path("items").size());
                assertEquals(2, first.path("nextPage").asInt());
                var hit = first.path("items").get(0);
                assertEquals("前".repeat(96) + keyWord + "后".repeat(96), hit.path("snippet").asText());
                var full = store.history(owner, id, hit.path("afterId").asLong(), 1).get(0);
                assertEquals(hit.path("id").asLong(), full.id());
                assertEquals(longText, full.content());
                var last = json.readTree(store.searchMemory(owner, id, keyWord, 2));
                assertEquals(2, last.path("items").size());
                assertTrue(last.path("items").get(0).path("id").asLong() > first.path("items").get(11).path("id").asLong());
                assertFalse(last.path("hasMore").asBoolean());
                assertEquals(keyWord + "的回答6", last.path("items").get(1).path("snippet").asText());
                assertTrue(json.readTree(store.searchMemory(owner, id, "独立会话", 1)).path("items").isEmpty());
            } finally {
                jdbc.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", owner);
            }
        }
    }

    @Test
    void failedAndExpiredRetriesRetainOneUserMessageAndFenceThePublicationTransaction() {
        try (var author = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            long id = store.create(owner).id();
            String slug = "studio-it-" + UUID.randomUUID();
            String key = "compose";
            try {
                var first = begin(owner, id, key);
                store.fail(owner, id, key, first.lease());
                assertTrue(store.recentCompleted(owner, id, 8).isEmpty());
                var retry = begin(owner, id, key);
                assertNotEquals(first.lease(), retry.lease());
                jdbc.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP(6) - INTERVAL 1 SECOND "
                        + "WHERE conversation_id=? AND lease=?", id, retry.lease());
                var active = begin(owner, id, key);
                assertNotEquals(retry.lease(), active.lease());
                store.fail(owner, id, key, retry.lease());
                var tx = new TransactionTemplate(transactions);
                assertEquals(SiteException.Kind.CONFLICT, assertThrows(SiteException.class, () ->
                        tx.executeWithoutResult(status -> {
                            publish(owner, slug);
                            store.finish(owner, id, key, retry.lease(), "已发布", slug);
                        })).kind());
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? AND slug=?",
                        Integer.class, owner, slug));
                assertEquals(1, store.history(owner, id).size());
                tx.executeWithoutResult(status -> {
                    publish(owner, slug);
                    store.finish(owner, id, key, active.lease(), "已发布", slug);
                });
                assertEquals("DONE", begin(owner, id, key).state());
                assertEquals(slug, store.recentCompleted(owner, id, 2).get(1).articleSlug());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? AND slug=? "
                        + "AND status='PUBLISHED' AND visibility='PUBLIC'", Integer.class, owner, slug));
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=? AND slug=?", owner, slug);
                jdbc.update("DELETE FROM studio_ai_conversation WHERE owner_id=? AND id=?", owner, id);
            }
        }
    }

    private void publish(long owner, String slug) {
        var content = new ArticleContent(slug, "TECH", "事务验收", null, "文章正文", null,
                List.of(), "PUBLIC", null, null);
        var draft = articles.create(owner, content);
        articles.transition(owner, draft.id(), draft.version(), PublicationAction.PUBLISH);
    }

    @Test
    void searchAndChunkReadsRespectOwnershipTrashVisibilityAndUnicodeOffsets() throws Exception {
        String marker = "studio-it-" + UUID.randomUUID();
        String body = "光".repeat(3999) + "🌞" + marker;
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            long owner = author.id();
            try {
                var draft = articles.create(owner, new ArticleContent(marker, "DIARY", "私密手记", null,
                        body, null, List.of("笔记"), "PRIVATE", null, null));
                articles.transition(owner, draft.id(), draft.version(), PublicationAction.TRASH);
                jdbc.update("INSERT INTO project (owner_id,slug,name,body_markdown,repository_url,status) "
                        + "VALUES (?,?,?,?,?,'PUBLISHED')", owner, marker, "作品笔记", body, "/projects/" + marker);
                long project = jdbc.queryForObject("SELECT id FROM project WHERE owner_id=? AND slug=?", Long.class, owner, marker);
                var hits = json.readTree(store.searchArticles(owner, marker, 1)).path("items");
                assertEquals(1, hits.size());
                assertTrue(hits.get(0).path("inTrash").asBoolean());
                assertEquals("PRIVATE", hits.get(0).path("visibility").asText());
                assertEquals("DIARY", hits.get(0).path("articleType").asText());
                assertEquals("笔记", hits.get(0).at("/tags/0").asText());
                assertFalse(hits.get(0).has("categoryId"));
                assertFalse(hits.get(0).has("publicUrl"));
                var first = json.readTree(store.readArticle(owner, draft.id(), 0));
                assertFalse(first.has("categoryId"));
                assertTrue(first.path("bodyMarkdown").asText().endsWith("🌞"));
                assertEquals(4000, first.path("nextOffset").asInt());
                var end = json.readTree(store.readArticle(owner, draft.id(), 4000));
                assertEquals(marker, end.path("bodyMarkdown").asText());
                assertFalse(end.path("hasMore").asBoolean());
                var projectHit = json.readTree(store.searchProjects(owner, marker, 1)).path("items").get(0);
                assertEquals("/projects/" + marker, projectHit.path("publicUrl").asText());
                assertEquals("/projects/" + marker, projectHit.path("repositoryUrl").asText());
                assertEquals(marker, json.readTree(store.readProject(owner, project, 4000)).path("bodyMarkdown").asText());
                assertTrue(json.readTree(store.searchArticles(other.id(), marker, 1)).path("items").isEmpty());
                assertTrue(json.readTree(store.searchProjects(other.id(), marker, 1)).path("items").isEmpty());
                assertEquals(SiteException.Kind.NOT_FOUND, assertThrows(SiteException.class, () ->
                        store.readArticle(other.id(), draft.id(), 0)).kind());
                assertEquals(SiteException.Kind.NOT_FOUND, assertThrows(SiteException.class, () ->
                        store.readProject(other.id(), project, 0)).kind());
                long id = store.create(owner).id();
                assertEquals(SiteException.Kind.NOT_FOUND, assertThrows(SiteException.class, () ->
                        store.history(other.id(), id)).kind());
                assertTrue(store.list(other.id()).isEmpty());
            } finally {
                jdbc.update("DELETE FROM studio_ai_conversation WHERE owner_id=?", owner);
                jdbc.update("DELETE FROM article WHERE owner_id=? AND slug=?", owner, marker);
                jdbc.update("DELETE FROM project WHERE owner_id=? AND slug=?", owner, marker);
            }
        }
    }
}
