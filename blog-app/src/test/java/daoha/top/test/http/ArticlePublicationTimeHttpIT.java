package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.content.adapter.repository.IArticleHistory;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 通过真实站主会话编辑发布时间，从归档、数据库和匿名访客接口核对结果。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticlePublicationTimeHttpIT {
    private static final String ADMIN = "/api/v1/admin/articles";
    private static final String PUBLIC = "/api/v1/articles";
    private static final ZoneOffset BEIJING = ZoneOffset.ofHours(8);
    private final LocalDate today = LocalDate.now(BEIJING);
    private final String tag = "pub-" + UUID.randomUUID();
    private AdminHttpFixture author;

    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired IArticleHistory history;

    @BeforeEach void login() {
        author = AdminHttpFixture.create(admins, http);
    }

    @AfterEach void cleanup() {
        if (author == null) return;
        try (var account = author) {
            db.update("DELETE FROM studio_activity WHERE owner_id=?", account.id());
            db.update("DELETE FROM article WHERE owner_id=?", account.id());
        }
    }

    private JsonNode request(HttpMethod method, String path, Object input, int expected) {
        var response = http.exchange(path, method, new HttpEntity<>(input, author.headers()), JsonNode.class);
        assertEquals(expected, response.getStatusCode().value(), () -> path + " " + response.getBody());
        if (expected == 200) assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private JsonNode guest(String suffix) {
        var response = http.getForEntity(PUBLIC + suffix, JsonNode.class);
        assertEquals(200, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
        return response.getBody().path("data");
    }

    private Map<String, Object> article(String slug) {
        return new HashMap<>(Map.of("slug", slug, "title", "沿途的邮筒", "articleType", "DIARY",
                "bodyMarkdown", "看见一只红色的邮筒。", "tags", List.of(tag), "visibility", "PUBLIC",
                "contentDate", today.minusDays(30).toString()));
    }

    private OffsetDateTime past(int days) {
        // 北京时间零点之后，UTC 仍是前一天。
        return today.minusDays(days).atTime(0, 7, 13).atOffset(BEIJING);
    }

    private JsonNode transition(String path, String action, int version) {
        return request(POST, path + "/" + action, Map.of("version", version), 200);
    }

    private Instant instant(JsonNode article, String field) {
        return Instant.parse(article.path(field).asText());
    }

    @Test void contentDateRejectsOutOfRangeYearsBeforeSavingOrScheduling() {
        var input = article(tag);
        input.put("contentDate", "0999-12-31");
        request(POST, ADMIN, input, 400);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));

        input.put("contentDate", "9999-12-31");
        var draft = request(POST, ADMIN, input, 200);
        long id = draft.required("id").asLong();
        String path = ADMIN + "/" + id;
        input.put("version", draft.required("version").asInt());
        input.put("contentDate", "+10000-01-01");
        request(PUT, path + "/autosave", input, 400);
        input.put("publicationTime", Instant.now().plusSeconds(3600).toString());
        request(POST, path + "/schedule", input, 400);
        assertEquals(draft, request(GET, path, null, 200));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM article WHERE id=? "
                + "AND content_date='9999-12-31' AND scheduled_at IS NULL", Integer.class, id));
    }

    @Test void editingPublishedTimeReordersVisitorListAndArchivesOriginalWithoutChangingContentDate() {
        var input = article(tag);
        long id = request(POST, ADMIN, input, 200).path("id").asLong();
        String path = ADMIN + "/" + id;
        var original = transition(path, "publish", 0);
        var second = article(tag + "-second");
        second.put("publicationTime", past(2).toString());
        long secondId = request(POST, ADMIN, second, 200).path("id").asLong();
        transition(ADMIN + "/" + secondId, "publish", 0);
        String filter = "?tag=" + tag;
        assertEquals(id, guest(filter).at("/items/0/id").asLong());

        var target = past(5);
        input.put("version", 1);
        input.put("publicationTime", target.toString());
        var edited = request(PUT, path, input, 200);
        assertEquals(2, edited.path("version").asInt());
        assertEquals(target.toInstant(), instant(edited, "publishedAt"));
        assertEquals(target.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime(),
                db.queryForObject("SELECT published_at FROM article WHERE id=?", LocalDateTime.class, id));
        assertEquals(instant(original, "publishedAt"), history.read(author.id(), id, 1).publishedAt());
        var detail = guest("/" + tag);
        for (var copy : List.of(request(GET, path, null, 200), detail)) {
            assertEquals(target.toInstant(), instant(copy, "publishedAt"));
            assertEquals(original.path("contentDate"), copy.path("contentDate"));
            assertEquals(original.path("bodyMarkdown"), copy.path("bodyMarkdown"));
        }
        assertFalse(detail.has("draftPublishedAt"));
        var list = guest(filter).path("items");
        assertEquals(List.of(tag + "-second", tag), list.findValuesAsText("slug"));
        assertEquals(target.toInstant(), instant(list.get(1), "publishedAt"));

        transition(path, "offline", 2);
        input.put("version", 3);
        input.put("publicationTime", past(3).toInstant().toString());
        assertEquals("OFFLINE", request(PUT, path, input, 200).path("status").asText());
        assertEquals(404, http.getForEntity(PUBLIC + "/" + tag, JsonNode.class).getStatusCode().value());
        assertEquals(past(3).toInstant(), instant(transition(path, "publish", 4), "publishedAt"));
    }

    @Test void draftPresetSurvivesAutosaveAndBecomesVisibleOnlyOnPublish() {
        var input = article(tag);
        input.put("publicationTime", past(8).toString());
        var draft = request(POST, ADMIN, input, 200);
        String path = ADMIN + "/" + draft.path("id").asLong();
        assertNull(draft.path("publishedAt").asText(null));
        assertEquals(past(8).toInstant(), instant(draft, "draftPublishedAt"));
        input.put("version", 0);
        input.put("publicationTime", past(4).toString());
        request(PUT, path + "/autosave", input, 200);
        input.put("version", 1);
        input.remove("publicationTime");
        input.put("title", "邮筒旁的长椅");
        request(PUT, path, input, 200);
        var after = request(GET, path, null, 200);
        assertEquals("DRAFT", after.path("status").asText());
        assertEquals(past(4).toInstant(), instant(after, "draftPublishedAt"));
        assertNull(after.path("publishedAt").asText(null));
        assertEquals(404, http.getForEntity(PUBLIC + "/" + tag, JsonNode.class).getStatusCode().value());

        var published = transition(path, "publish", 2);
        assertNull(published.path("draftPublishedAt").asText(null));
        assertEquals(past(4).toInstant(), instant(guest("/" + tag), "publishedAt"));
        input.put("version", 3);
        input.put("contentDate", today.minusDays(1).toString());
        input.put("publicationTime", null);
        var saved = request(PUT, path, input, 200);
        assertEquals(past(4).toInstant(), instant(saved, "publishedAt"));
        assertEquals(input.get("contentDate"), guest("/" + tag).path("contentDate").asText());
    }

    @Test void clearingPresetRestoresDefaultPublicationAtServerTime() {
        var input = article(tag);
        input.put("publicationTime", past(6).toString());
        String path = ADMIN + "/" + request(POST, ADMIN, input, 200).path("id").asLong();
        input.put("version", 0);
        input.put("publicationTime", "");
        request(PUT, path + "/autosave", input, 200);
        assertNull(request(GET, path, null, 200).path("draftPublishedAt").asText(null));
        var start = db.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        var published = instant(transition(path, "publish", 1), "publishedAt");
        var end = db.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        assertFalse(published.isBefore(start.toInstant(ZoneOffset.UTC)));
        assertFalse(published.isAfter(end.toInstant(ZoneOffset.UTC)));
    }

    @Test void invalidTimestampsStaleVersionsAndOtherOwnersCannotChangePublication() {
        var input = article(tag);
        String future = today.plusDays(2).atStartOfDay().atOffset(BEIJING).toString();
        input.put("publicationTime", future);
        request(POST, ADMIN, input, 400);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));
        input.remove("publicationTime");
        long id = request(POST, ADMIN, input, 200).path("id").asLong();
        String path = ADMIN + "/" + id;
        input.put("version", 0);
        input.put("publicationTime", future);
        request(PUT, path + "/autosave", input, 400);
        var original = transition(path, "publish", 0);
        input.put("publicationTime", past(7).toString());
        request(PUT, path, input, 409);
        input.put("version", 1);
        try (var other = AdminHttpFixture.create(admins, http)) {
            var response = http.exchange(path, PUT, new HttpEntity<>(input, other.headers()), JsonNode.class);
            assertEquals(404, response.getStatusCode().value());
        }
        input.put("title", "不应保存的修改");
        for (var invalid : List.of("", "invalid", "2024-01-01T08:00:00", future)) {
            input.put("publicationTime", invalid);
            request(PUT, path, input, 400);
        }
        assertEquals(original, request(GET, path, null, 200));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_revision WHERE article_id=?", Integer.class, id));
    }
}
