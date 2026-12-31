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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 经过真实会话、写作台和访客接口检验专栏管理，独立查询 MySQL 核对最终归属。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleSeriesManagementHttpIT {
    private static final String SERIES = "/api/v1/admin/series";
    private static final String ARTICLES = "/api/v1/admin/articles";
    private static final String PUBLIC = "/api/v1/articles";
    private final String marker = "series-" + UUID.randomUUID();
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired IAdminUserDao admins;
    private AdminHttpFixture author;

    @BeforeEach void login() { author = AdminHttpFixture.create(admins, http); }

    @AfterEach void cleanup() {
        if (author == null) return;
        try (var account = author) {
            db.update("DELETE FROM article WHERE owner_id=?", account.id());
            db.update("DELETE FROM article_series WHERE owner_id=?", account.id());
        }
    }

    private JsonNode call(AdminHttpFixture user, HttpMethod method, String path, Object body, int... expected) {
        var headers = user == null ? AdminHttpFixture.writeHeaders() : user.headers();
        var response = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        int status = response.getStatusCode().value();
        assertTrue(Arrays.stream(expected).anyMatch(code -> code == status), () -> method + " " + path + " " + response);
        assertNotNull(response.getBody());
        if (status == 200) assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private JsonNode get(String path) { return call(author, GET, path, null, 200); }
    private JsonNode visit(String path) { return call(null, GET, path, null, 200); }
    private JsonNode post(String path, Object data) { return call(author, POST, path, data, 200); }
    private long id(JsonNode item) { return item.required("id").longValue(); }
    private long version(JsonNode item) { return item.required("version").longValue(); }
    private long createSeries(String name) { return id(post(SERIES, Map.of("name", name))); }

    private List<Long> ids(JsonNode rows) {
        assertTrue(rows.isArray());
        List<Long> result = new ArrayList<>();
        rows.forEach(row -> result.add(id(row)));
        return result;
    }

    private Map<String, Object> input(long series, String title) {
        return new HashMap<>(Map.of("seriesId", series, "slug", marker + "-" + UUID.randomUUID(),
                "title", title, "articleType", "TECH", "bodyMarkdown", marker, "visibility", "PUBLIC"));
    }

    private JsonNode transition(JsonNode article, String action) {
        return post(ARTICLES + "/" + id(article) + "/" + action, Map.of("version", version(article)));
    }

    private JsonNode publish(long series, String title) {
        return transition(post(ARTICLES, input(series, title)), "publish");
    }

    @Test void renameIsOwnedUniqueAndVisibleWithoutRepublishing() {
        long series = createSeries("实习");
        createSeries("学习");
        var article = publish(series, "第一场面试");
        String path = SERIES + "/" + series;
        long version = version(get(path));
        var change = Map.of("name", "  实习面试  ", "version", version);
        call(null, GET, path, null, 401);
        try (var other = AdminHttpFixture.create(admins, http)) {
            call(other, GET, path, null, 404);
            call(other, PUT, path, change, 404);
            call(other, PUT, path + "/order", Map.of("version", version, "articleIds", List.of(id(article))), 404);
            call(other, DELETE, path + "?version=" + version, null, 404);
        }
        call(author, PUT, path, Map.of("name", "  ", "version", version), 400);
        call(author, PUT, path, Map.of("name", "学习", "version", version), 409);
        var renamed = call(author, PUT, path, change, 200);
        assertTrue(version(renamed) > version);
        assertEquals("实习面试", get(path).required("name").asText());
        assertEquals("实习面试", db.queryForObject("SELECT name FROM article_series WHERE id=?", String.class, series));
        assertEquals("实习面试", visit(PUBLIC + "/" + article.get("slug").asText()).required("seriesName").asText());
        assertEquals("实习面试", visit(PUBLIC + "?seriesId=" + series).at("/items/0/seriesName").asText());
        call(author, PUT, path, Map.of("name", "旧窗口", "version", version), 409);
        call(author, DELETE, path, null, 400);
        call(author, DELETE, path + "?version=" + version, null, 409);
        assertEquals(renamed, get(path));
    }

    @Test void completeOrderAppliesBeforePaginationAndOnlyWithinItsSeries() {
        long series = createSeries("实习面试"), other = createSeries("笔记");
        String path = SERIES + "/" + series, query = PUBLIC + "?seriesId=" + series;
        long first = id(publish(series, "简历")), last = id(publish(series, "复盘"));
        long draft = id(post(ARTICLES, input(series, "准备中")));
        long foreign = id(post(ARTICLES, input(other, "读书")));
        var original = get(path);
        long version = version(original);
        for (var invalid : List.of(List.of(first, first, last), List.of(first, last), List.of(first, foreign, last))) {
            call(author, PUT, path + "/order", Map.of("version", version, "articleIds", invalid), 400, 409);
            assertEquals(original, get(path));
        }
        var order = List.of(first, draft, last);
        var saved = call(author, PUT, path + "/order", Map.of("version", version, "articleIds", order), 200);
        assertTrue(version(saved) > version);
        assertEquals(order, ids(get(path).required("articles")));
        call(author, PUT, path + "/order", Map.of("version", version, "articleIds", List.of(last, draft, first)), 409);
        var page = visit(query + "&size=1&page=1");
        assertEquals(2, page.required("total").asInt());
        assertEquals(List.of(first), ids(page.required("items")));
        assertEquals(List.of(last), ids(visit(query + "&size=1&page=2").required("items")));
        assertEquals(List.of(last, first), ids(visit(PUBLIC + "?keyword=" + marker).required("items")));

        long added = id(publish(series, "补充资料"));
        call(author, PUT, path + "/order", Map.of("version", version(saved), "articleIds", order), 409);
        assertEquals(List.of(first, last, added), ids(visit(query).required("items")));
        String articlePath = ARTICLES + "/" + first;
        var article = get(articlePath);
        var move = input(other, "简历");
        move.put("slug", article.get("slug").asText());
        move.put("version", version(article));
        var moved = call(author, PUT, articlePath, move, 200);
        assertEquals(List.of(last, added), ids(visit(query).required("items")));
        assertEquals(List.of(first), ids(visit(PUBLIC + "?seriesId=" + other).required("items")));
        move.put("seriesId", series);
        move.put("version", version(moved));
        call(author, PUT, articlePath, move, 200);
        assertEquals(List.of(last, added, first), ids(visit(query).required("items")), "重新加入时原位置已失效");
    }

    @Test void deletionOnlyDetachesArticlesAndPreservesEveryPublicationState() {
        long series = createSeries("面试");
        String path = SERIES + "/" + series;
        var visible = publish(series, "简历");
        var privateInput = input(series, "私密记录");
        privateInput.put("visibility", "PRIVATE");
        var planned = input(series, "预约");
        planned.put("publicationTime", Instant.now().plusSeconds(3600).toString());
        var originals = List.of(visible, transition(post(ARTICLES, privateInput), "publish"),
                post(ARTICLES, input(series, "草稿")), transition(publish(series, "下线"), "offline"),
                transition(publish(series, "回收"), "trash"), post(ARTICLES + "/schedule", planned));
        var detail = get(path);
        assertEquals(originals.size(), detail.required("articles").size());
        assertTrue(call(author, DELETE, path + "?version=" + version(detail), null, 200).isNull());
        call(author, GET, path, null, 404);
        assertFalse(ids(get(SERIES)).contains(series));
        assertFalse(ids(visit("/api/v1/series")).contains(series));
        assertEquals(0, visit(PUBLIC + "?seriesId=" + series).required("total").asInt());
        assertEquals(originals.size(), db.queryForObject(
                "SELECT COUNT(*) FROM article WHERE owner_id=? AND series_id IS NULL", Integer.class, author.id()));
        for (var before : originals) {
            var after = get(ARTICLES + "/" + id(before));
            assertTrue(after.required("seriesId").isNull() && after.required("seriesName").isNull());
            assertTrue(version(after) > version(before));
            for (String key : List.of("slug", "title", "bodyMarkdown", "articleType", "visibility", "status",
                    "publishedAt", "deletedAt", "scheduledAt", "scheduleFailed"))
                assertEquals(before.required(key), after.required(key), key);
            String url = PUBLIC + "/" + before.get("slug").asText();
            if (id(before) == id(visible)) assertTrue(visit(url).required("seriesId").isNull());
            else call(null, GET, url, null, 404);
        }
        assertNotEquals(series, createSeries("面试"), "删除后可复用名称，旧链接不能指向新专栏");
    }

    @Test void deletingWhileMovingAnArticleKeepsTheWinningWriteAndRejectsTheStaleOne() throws Exception {
        long source = createSeries("原专栏"), target = createSeries("新专栏");
        String path = SERIES + "/" + source;
        var article = publish(source, "整理面试笔记");
        var change = input(target, "整理面试笔记");
        change.put("slug", article.get("slug").asText());
        change.put("version", version(article));
        String articlePath = ARTICLES + "/" + id(article);
        String removal = path + "?version=" + version(get(path));
        var start = new CountDownLatch(1);
        var moving = CompletableFuture.supplyAsync(() -> {
            start.countDown();
            return call(author, PUT, articlePath, change, 200, 409);
        });
        assertTrue(start.await(5, TimeUnit.SECONDS));
        call(author, DELETE, removal, null, 200, 409);
        var moved = moving.get(10, TimeUnit.SECONDS);
        var retained = get(articlePath);
        assertEquals("PUBLISHED", retained.required("status").textValue());
        assertEquals(article.required("bodyMarkdown"), retained.required("bodyMarkdown"));
        if (moved.isNull()) {
            call(author, GET, path, null, 404);
            assertTrue(retained.required("seriesId").isNull());
        } else {
            assertEquals(target, retained.required("seriesId").longValue());
            assertTrue(get(path).required("articles").isEmpty());
        }
    }

    @Test void restoringOldTextAfterSeriesDeletionCannotRecreateOrRebindTheSeries() {
        long series = createSeries("随笔");
        String path = SERIES + "/" + series;
        var fields = input(series, "第一稿");
        var draft = post(ARTICLES, fields);
        String article = ARTICLES + "/" + id(draft);
        fields.put("title", "第二稿");
        fields.put("version", version(draft));
        call(author, PUT, article, fields, 200);
        call(author, DELETE, path + "?version=" + version(get(path)), null, 200);
        createSeries("随笔");
        long version = version(get(article));
        String reviews = "/api/v1/admin/ai/reviews";
        var preview = post(reviews, Map.of("operation", "restore_article", "fields",
                Map.of("articleId", id(draft), "version", version, "restoreVersion", version(draft))));
        assertTrue(preview.at("/after/seriesId").isNull());
        post(reviews + "/" + id(preview.required("ticket")) + "/apply", Map.of("version", version));
        var restored = get(article);
        assertEquals("第一稿", restored.required("title").textValue());
        assertTrue(restored.required("seriesId").isNull());
    }
}
