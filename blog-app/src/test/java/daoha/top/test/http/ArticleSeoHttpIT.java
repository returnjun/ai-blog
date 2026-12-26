package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 通过实际站主会话和匿名请求检查展示设置、正文、历史网址与数据库事务。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleSeoHttpIT {
    private static final String ADMIN = "/api/v1/admin/articles";
    private static final String PUBLIC = "/api/v1/articles";
    private static final String REDIRECT = "/api/v1/seo/redirects/";
    private final String tag = "seo-" + UUID.randomUUID();
    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    private AdminHttpFixture owner;

    @BeforeEach void login() { owner = AdminHttpFixture.create(admins, http); }

    @AfterEach void cleanup() {
        if (owner != null) {
            try (var account = owner) {
                db.update("DELETE FROM article WHERE owner_id=?", account.id());
            }
        }
    }

    @Test void seoAndArticleHaveIndependentVersionsAndUpdatedTimes() {
        long id = draft(tag, "TECH");
        String path = ADMIN + "/" + id;
        String seo = path + "/seo";
        var article = transition(id, "publish", 0);
        var defaults = admin(GET, seo, null, 200);
        assertEquals(0, defaults.required("version").asLong());
        assertFalse(defaults.required("noIndex").asBoolean());
        for (String key : List.of("title", "description", "coverAlt")) assertEquals("", defaults.required(key).asText());
        assertTrue(guest(PUBLIC + "/" + tag, 200).required("seo").isNull());
        var settings = Map.of("title", "  文章的搜索标题  ", "description", "自定义摘要", "coverAlt", "红色邮筒",
                "noIndex", true, "version", 0);
        var saved = admin(PUT, seo, settings, 200);
        assertEquals(1, saved.required("version").asLong());
        assertEquals("文章的搜索标题", saved.required("title").asText());
        assertEquals(saved, admin(GET, seo, null, 200));
        admin(PUT, seo, settings, 409);
        assertEquals(article, admin(GET, path, null, 200));
        var updated = db.queryForObject("SELECT seo_updated_at FROM article_seo WHERE article_id=?",
                LocalDateTime.class, id).toInstant(ZoneOffset.UTC);
        var detail = guest(PUBLIC + "/" + tag, 200);
        var summary = guest(PUBLIC + "?tag=" + tag, 200).at("/items/0");
        for (var item : List.of(detail, summary)) {
            assertEquals(article.required("title"), item.required("title"));
            assertEquals(article.required("summary"), item.required("summary"));
            assertEquals(updated, Instant.parse(item.required("updatedAt").asText()));
            assertEquals(4, item.required("seo").size());
            for (String key : List.of("title", "description", "coverAlt", "noIndex"))
                assertEquals(saved.required(key), item.required("seo").required(key));
        }
        assertEquals(article.required("bodyMarkdown"), detail.required("bodyMarkdown"));
        assertFalse(summary.has("bodyMarkdown"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_revision WHERE article_id=?", Integer.class, id));
        var changed = edit(id, tag, "PUBLIC", 1);
        assertEquals(saved, admin(GET, seo, null, 200));
        assertEquals(changed.required("updatedAt"), guest(PUBLIC + "/" + tag, 200).required("updatedAt"));
        var cleared = admin(PUT, seo, Map.of("version", 1, "title", "", "description", " ", "coverAlt", "", "noIndex", false), 200);
        assertEquals(2, cleared.required("version").asLong());
        assertTrue(guest(PUBLIC + "/" + tag, 200).required("seo").isNull());
        assertTrue(guest(PUBLIC + "?tag=" + tag, 200).at("/items/0/seo").isNull());
        admin(PUT, seo, settings, 409);
        assertEquals(cleared, admin(GET, seo, null, 200));
        assertEquals(changed, admin(GET, path, null, 200));
        assertEquals(2, db.queryForObject("""
                SELECT COUNT(*) FROM studio_activity WHERE owner_id=? AND resource_id=? AND action='ARTICLE_SEO'
                """, Integer.class, owner.id(), id));
    }

    @Test void independentPagesSupportSeoWithoutExposingDraftsOrGrantingAnotherOwnerAccess() {
        long id = draft(tag, "PAGE");
        String path = ADMIN + "/" + id + "/seo";
        var settings = Map.of("title", "单页标题", "version", 0);
        assertEquals(401, http.getForEntity(path, JsonNode.class).getStatusCode().value());
        var headers = owner.headers();
        headers.remove("X-Blog-Request");
        assertEquals(403, http.exchange(path, PUT, new HttpEntity<>(settings, headers), JsonNode.class).getStatusCode().value());
        try (var other = AdminHttpFixture.create(admins, http)) {
            for (var method : List.of(GET, PUT))
                assertEquals(404, http.exchange(path, method, new HttpEntity<>(method == GET ? null : settings,
                        other.headers()), JsonNode.class).getStatusCode().value());
        }
        var saved = admin(PUT, path, settings, 200);
        assertFalse(saved.required("noIndex").asBoolean());
        guest(PUBLIC + "/" + tag, 404);
        assertEquals(0, guest(PUBLIC + "?type=PAGE&tag=" + tag, 200).required("total").asInt());
        transition(id, "publish", 0);
        assertEquals("单页标题", guest(PUBLIC + "/" + tag, 200).at("/seo/title").asText());
        assertEquals("单页标题", guest(PUBLIC + "?type=PAGE&tag=" + tag, 200).at("/items/0/seo/title").asText());
        transition(id, "trash", 1);
        guest(PUBLIC + "/" + tag, 404);
        admin(GET, path, null, 404);
        admin(PUT, path, Map.of("version", 1), 404);
        transition(id, "restore", 2);
        assertEquals(saved, admin(GET, path, null, 200));
    }

    @Test void invalidInputAndConcurrentSavesNeverOverwriteANewerVersion() throws Exception {
        long id = draft(tag, "TECH");
        String path = ADMIN + "/" + id + "/seo";
        for (var invalid : List.of(Map.of("title", "无版本"), Map.of("version", -1),
                Map.of("version", 0, "title", "题".repeat(121)),
                Map.of("version", 0, "description", "文".repeat(301)),
                Map.of("version", 0, "coverAlt", "图".repeat(161)))) {
            admin(PUT, path, invalid, 400);
        }
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_seo WHERE article_id=?", Integer.class, id));
        var executor = Executors.newFixedThreadPool(2);
        try {
            for (int version : List.of(0, 1)) {
                Callable<Integer> save = () -> http.exchange(path, PUT, new HttpEntity<>(Map.of(
                        "title", "题".repeat(120), "description", "文".repeat(300), "coverAlt", "图".repeat(160),
                        "version", version), owner.headers()), JsonNode.class).getStatusCode().value();
                var results = executor.invokeAll(List.of(save, save));
                int a = results.get(0).get(), b = results.get(1).get();
                assertEquals(200, Math.min(a, b));
                assertEquals(409, Math.max(a, b));
                assertEquals(version + 1, admin(GET, path, null, 200).required("version").asInt());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void redirectsFollowOnlyPublicHistoryAndCurrentVisibilityWithNoChainsOrLoops() {
        String draftSlug = tag + "-draft", privateSlug = tag + "-private", interim = tag + "-interim";
        String finalSlug = tag + "-final";
        long id = draft(draftSlug, "TECH");
        edit(id, tag, "PUBLIC", 0);
        transition(id, "publish", 1);
        guest(REDIRECT + draftSlug, 404);
        guest(REDIRECT + tag, 404);
        edit(id, interim, "PUBLIC", 2);
        redirect(tag, interim);
        edit(id, privateSlug, "PRIVATE", 3);
        guest(REDIRECT + tag, 404);
        guest(REDIRECT + interim, 404);
        guest(PUBLIC + "/" + privateSlug, 404);
        edit(id, finalSlug, "PUBLIC", 4);
        redirect(tag, finalSlug);
        redirect(interim, finalSlug);
        for (String unavailable : List.of(draftSlug, privateSlug, finalSlug, "Bad--Slug"))
            guest(REDIRECT + unavailable, 404);
        transition(id, "offline", 5);
        guest(REDIRECT + tag, 404);
        transition(id, "publish", 6);
        redirect(tag, finalSlug);
        transition(id, "trash", 7);
        guest(REDIRECT + tag, 404);
        transition(id, "restore", 8);
        redirect(tag, finalSlug);

        long replacement = draft(tag, "TECH");
        guest(REDIRECT + tag, 404);
        transition(replacement, "publish", 0);
        guest(REDIRECT + tag, 404);
        edit(replacement, tag + "-replacement", "PUBLIC", 1);
        redirect(tag, tag + "-replacement");
        redirect(interim, finalSlug);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article_public_slug WHERE slug IN (?,?)",
                Integer.class, draftSlug, privateSlug));
    }

    private void redirect(String from, String to) {
        var data = guest(REDIRECT + from, 200);
        assertEquals(1, data.size());
        assertEquals(to, data.required("slug").asText());
    }

    private long draft(String slug, String type) {
        var content = Map.of("slug", slug, "articleType", type, "visibility", "PUBLIC", "title", "原题",
                "summary", "原摘要", "bodyMarkdown", "正文", "tags", List.of(tag));
        return admin(POST, ADMIN, content, 200).required("id").asLong();
    }

    private JsonNode edit(long id, String slug, String visibility, int version) {
        var content = Map.of("version", version, "slug", slug, "articleType", "TECH",
                "visibility", visibility, "title", "改后的标题", "bodyMarkdown", "有改动的正文", "tags", List.of(tag));
        return admin(PUT, ADMIN + "/" + id, content, 200);
    }

    private JsonNode transition(long id, String action, int version) {
        return admin(POST, ADMIN + "/" + id + "/" + action, Map.of("version", version), 200);
    }

    private JsonNode admin(HttpMethod method, String path, Object body, int expected) {
        return data(http.exchange(path, method, new HttpEntity<>(body, owner.headers()), JsonNode.class), expected);
    }

    private JsonNode guest(String path, int expected) {
        return data(http.getForEntity(path, JsonNode.class), expected);
    }

    private JsonNode data(ResponseEntity<JsonNode> response, int expected) {
        assertEquals(expected, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
        assertNotNull(response.getBody());
        if (expected == 200) assertEquals("0000", response.getBody().required("code").asText());
        else assertFalse(response.getBody().hasNonNull("data"));
        return response.getBody().path("data");
    }
}
