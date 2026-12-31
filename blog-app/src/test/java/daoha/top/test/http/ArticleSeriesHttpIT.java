package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 用独立站主的真实会话编辑文章，通过访客 HTTP 与已提交的 MySQL 记录交叉核对专栏。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleSeriesHttpIT {
    private static final String SERIES = "/api/v1/admin/series";
    private static final String ARTICLES = "/api/v1/admin/articles";
    private static final String PUBLIC = "/api/v1/articles";
    private static final String REVIEWS = "/api/v1/admin/ai/reviews";
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired IAdminUserDao admins;
    private AdminHttpFixture author;

    @BeforeEach void login() { author = AdminHttpFixture.create(admins, http); }

    @AfterEach void cleanup() {
        if (author != null) remove(author);
    }

    private void remove(AdminHttpFixture user) {
        try (user) {
            db.update("DELETE FROM article WHERE owner_id=?", user.id());
            db.update("DELETE FROM article_series WHERE owner_id=?", user.id());
        }
    }

    private JsonNode call(AdminHttpFixture user, HttpMethod method, String path, Object body, int status) {
        var headers = user == null ? AdminHttpFixture.writeHeaders() : user.headers();
        var response = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(status, response.getStatusCode().value(), () -> path + " " + response.getBody());
        assertNotNull(response.getBody());
        if (status == 200) assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private JsonNode visit(String path) { return call(null, GET, path, null, 200); }
    private JsonNode post(String path, Object body) { return call(author, POST, path, body, 200); }
    private long id(JsonNode item) { return item.required("id").asLong(); }
    private int version(JsonNode item) { return item.required("version").asInt(); }
    private String path(JsonNode item) { return ARTICLES + "/" + id(item); }
    private long series(String name) { return id(post(SERIES, Map.of("name", name))); }

    private Map<String, Object> article(String type) {
        return new HashMap<>(Map.of("slug", "series-" + UUID.randomUUID(), "articleType", type,
                "visibility", "PUBLIC", "title", "面试笔记", "bodyMarkdown", "实习准备", "tags", List.of("Java")));
    }

    private JsonNode transition(JsonNode article, String action) {
        return post(path(article) + "/" + action, Map.of("version", version(article)));
    }

    private void assertStored(JsonNode article, Long seriesId, String name) {
        assertEquals(seriesId, db.queryForObject("SELECT series_id FROM article WHERE owner_id=? AND id=?",
                Long.class, author.id(), id(article)));
        if (seriesId == null) {
            assertTrue(article.required("seriesId").isNull());
            assertTrue(article.required("seriesName").isNull());
        } else {
            assertEquals(seriesId, article.required("seriesId").longValue());
            assertEquals(name, article.required("seriesName").textValue());
        }
    }

    private void assertPublicCount(long seriesId, int count) {
        var list = visit("/api/v1/series");
        assertTrue(list.isArray());
        int matches = 0;
        for (var item : list) {
            if (id(item) != seriesId) continue;
            matches++;
            assertEquals(count, item.required("articleCount").asInt());
            assertEquals("实习面试", item.required("name").asText());
        }
        assertEquals(count == 0 ? 0 : 1, matches, "没有公开文章的专栏不应出现在访客目录");
    }

    @Test void namesAndAssignmentsAreScopedToTheSignedInAuthor() {
        call(null, GET, SERIES, null, 401);
        call(null, POST, SERIES, Map.of("name", "实习面试"), 401);
        for (String name : List.of("  \t ", "长".repeat(61))) call(author, POST, SERIES, Map.of("name", name), 400);
        var own = post(SERIES, Map.of("name", "  实习面试  "));
        assertEquals("实习面试", own.required("name").asText());
        call(author, POST, SERIES, Map.of("name", "实习面试"), 409);
        var other = AdminHttpFixture.create(admins, http);
        try {
            var theirs = call(other, POST, SERIES, Map.of("name", "实习面试"), 200);
            assertNotEquals(id(own), id(theirs));
            var mine = call(author, GET, SERIES, null, 200);
            assertEquals(1, mine.size());
            assertEquals(own, mine.get(0));
            var input = article("PAGE");
            input.put("seriesId", id(own));
            call(author, POST, ARTICLES, input, 400);
            input.put("articleType", "TECH");
            for (Object invalid : List.of(0, id(own) + 0.9, "")) {
                input.put("seriesId", invalid);
                call(author, POST, ARTICLES, input, 400);
            }
            input.put("seriesId", Long.MAX_VALUE);
            call(author, POST, ARTICLES, input, 404);
            input.put("seriesId", id(theirs));
            call(author, POST, ARTICLES, input, 404);
            input.put("publicationTime", Instant.now().plusSeconds(3600).toString());
            call(author, POST, ARTICLES + "/schedule", input, 404);
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));
        } finally {
            remove(other);
        }
    }

    @Test void optionalMembershipCanBeSavedMovedAndClearedWithVersionChecks() {
        long first = series("实习面试"), second = series("复盘");
        var input = article("TECH");
        var draft = post(ARTICLES, input);
        assertStored(draft, null, null);
        var ordinary = transition(draft, "publish");
        String url = PUBLIC + "/" + input.get("slug");
        assertStored(visit(url), null, null);
        input.put("seriesId", first);
        input.put("version", version(ordinary));
        var assigned = call(author, PUT, path(draft), input, 200);
        assertStored(visit(url), first, "实习面试");
        assertStored(call(author, GET, ARTICLES, null, 200).at("/items/0"), first, "实习面试");
        input.put("seriesId", second);
        call(author, PUT, path(draft), input, 409);
        assertStored(call(author, GET, path(draft), null, 200), first, "实习面试");
        input.put("version", version(assigned));
        var moved = call(author, PUT, path(draft), input, 200);
        assertStored(moved, second, "复盘");
        assertPublicCount(first, 0);
        input.put("seriesId", null);
        input.put("version", version(moved));
        call(author, PUT, path(draft), input, 200);
        assertStored(visit(url), null, null);
        assertEquals(0, visit(PUBLIC + "?seriesId=" + second).required("total").asInt());
    }

    @Test void directoryAndFilteredPagesOnlyCountVisibleArticlesAcrossTypes() {
        long series = series("实习面试");
        var input = article("TECH");
        input.put("seriesId", series);
        var draft = post(ARTICLES, input);
        var life = article("LIFE");
        life.put("seriesId", series);
        life.put("visibility", "PRIVATE");
        transition(post(ARTICLES, life), "publish");
        assertPublicCount(series, 0);
        var live = transition(draft, "publish");
        var diary = article("DIARY");
        diary.put("seriesId", series);
        var second = transition(post(ARTICLES, diary), "publish");
        transition(post(ARTICLES, article("TECH")), "publish");
        assertPublicCount(series, 2);
        String query = PUBLIC + "?seriesId=" + series;
        var page = visit(query + "&size=1&page=2");
        assertEquals(2, page.required("total").asInt());
        assertEquals(1, page.required("items").size());
        var result = visit(query + "&type=TECH&tag=Java&keyword=实习");
        assertEquals(1, result.required("total").asInt());
        assertEquals(id(live), id(result.at("/items/0")));
        assertStored(result.at("/items/0"), series, "实习面试");
        assertEquals(0, visit(query + "&tag=Jav").required("total").asInt());
        transition(second, "offline");
        assertPublicCount(series, 1);
        transition(live, "trash");
        assertPublicCount(series, 0);
        assertEquals(0, visit(query).required("total").asInt());
        for (String value : List.of("", "-1", "0", "abc", "0" + series, "1.9")) call(null, GET, PUBLIC + "?seriesId=" + value, null, 400);
    }

    @Test void autosaveSchedulingAndReviewHistoryRetainTheSelectedSeries() {
        long first = series("实习面试"), second = series("复盘");
        var input = article("TECH");
        var draft = post(ARTICLES, input);
        input.put("version", version(draft));
        input.put("seriesId", first);
        var saved = call(author, PUT, path(draft) + "/autosave", input, 200);
        assertStored(saved, first, "实习面试");
        input.put("version", version(saved));
        input.put("seriesId", second);
        input.put("publicationTime", Instant.now().plusSeconds(3600).toString());
        var planned = post(path(draft) + "/schedule", input);
        assertStored(planned, second, "复盘");
        var current = transition(planned, "cancel-schedule");
        var preview = post(REVIEWS, Map.of("operation", "restore_article", "fields",
                Map.of("articleId", id(draft), "version", version(current), "restoreVersion", version(saved))));
        assertEquals(second, preview.at("/before/seriesId").asLong());
        assertEquals(first, preview.at("/after/seriesId").asLong());
        post(REVIEWS + "/" + id(preview.required("ticket")) + "/apply", Map.of("version", version(current)));
        var restored = call(author, GET, path(draft), null, 200);
        assertStored(restored, first, "实习面试");
        var edit = post(REVIEWS, Map.of("operation", "update_article_metadata", "fields",
                Map.of("articleId", id(draft), "version", version(restored), "title", "校招面试笔记")));
        assertEquals(first, edit.at("/after/seriesId").asLong());
    }
}
