package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 两个真实账号通过 HTTP 编辑、发布和回收文章；SQL 查询独立核对提交与回滚。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContentManagementHttpIT {
    private static final String ADMIN = "/api/v1/admin/articles";
    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void articleCategoryRoutesAreRetiredForReadersAndAuthors() {
        assertEquals(HttpStatus.NOT_FOUND, http.getForEntity("/api/v1/categories", String.class).getStatusCode());
        String path = "/api/v1/admin/categories";
        try (var author = AdminHttpFixture.create(admins, http)) {
            assertEquals(HttpStatus.NOT_FOUND, call(author, HttpMethod.GET, path, null).getStatusCode());
            assertEquals(HttpStatus.NOT_FOUND, call(author, HttpMethod.POST, path, Map.of()).getStatusCode());
            assertEquals(HttpStatus.NOT_FOUND, call(author, HttpMethod.PUT, path + "/0", Map.of()).getStatusCode());
            assertEquals(HttpStatus.NOT_FOUND, call(author, HttpMethod.DELETE, path + "/0", null).getStatusCode());
        }
    }

    @Test
    void privateDiaryExplicitPublicationOwnershipAndRecycle() {
        String slug = "it-" + UUID.randomUUID();
        String readerEmail = slug + "@example.org";
        String publicDetail = "/api/v1/articles/" + slug;
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                assertEquals(401, http.getForEntity(ADMIN, JsonNode.class).getStatusCode().value());
                Map<String, Object> draft = new HashMap<>(Map.of("slug", slug, "articleType", "DIARY",
                        "title", "私密日记", "summary", slug, "visibility", "PRIVATE",
                        "tags", List.of(" Java ", "Java", "", "日记"), "bodyMarkdown", "第一次编辑"));
                var created = ok(call(author, HttpMethod.POST, ADMIN, draft));
                long id = created.path("id").asLong();
                String path = ADMIN + "/" + id;
                assertEquals(0, created.path("version").asInt());
                assertFalse(created.has("categoryId"));
                assertEquals(2, created.path("tags").size());
                assertEquals("Java", created.path("tags").get(0).asText());
                assertEquals("DRAFT", created.path("status").asText());
                assertEquals(404, call(other, HttpMethod.GET, path, null).getStatusCode().value());
                assertEquals(404, call(other, HttpMethod.POST, path + "/publish", Map.of("version", 0)).getStatusCode().value());
                draft.put("version", 0);
                draft.put("bodyMarkdown", "明确保存后展示的内容");
                assertEquals(1, ok(call(author, HttpMethod.PUT, path + "/autosave", draft)).path("version").asInt());
                assertEquals(409, call(author, HttpMethod.PUT, path, draft).getStatusCode().value());
                var privateFinal = ok(call(author, HttpMethod.POST, path + "/publish", Map.of("version", 1)));
                assertEquals("PUBLISHED", privateFinal.path("status").asText());
                assertEquals(404, http.getForEntity(publicDetail, JsonNode.class).getStatusCode().value());
                var reader = readerSession(readerEmail);
                assertEquals(404, http.exchange(publicDetail, HttpMethod.GET,
                        new HttpEntity<>(reader), JsonNode.class).getStatusCode().value());
                assertEquals(401, http.exchange(ADMIN + "?visibility=PRIVATE", HttpMethod.GET,
                        new HttpEntity<>(reader), JsonNode.class).getStatusCode().value());
                assertEquals(404, call(other, HttpMethod.GET, path, null).getStatusCode().value());
                assertEquals("明确保存后展示的内容", ok(call(author, HttpMethod.GET, path, null)).path("bodyMarkdown").asText());
                String query = "/api/v1/articles?type=DIARY&tag=Java&keyword=" + slug;
                assertEquals(0, ok(http.getForEntity(query, JsonNode.class)).path("total").asInt());
                draft.put("version", 2);
                draft.put("visibility", "PUBLIC");
                assertEquals(409, call(author, HttpMethod.PUT, path + "/autosave", draft).getStatusCode().value());
                assertEquals(3, ok(call(author, HttpMethod.PUT, path, draft)).path("version").asInt());
                assertEquals("明确保存后展示的内容", ok(http.getForEntity(publicDetail, JsonNode.class)).path("bodyMarkdown").asText());
                var publicList = ok(http.getForEntity(query, JsonNode.class));
                assertEquals(1, publicList.path("total").asLong());
                var summary = publicList.path("items").get(0);
                assertEquals(id, summary.path("id").asLong());
                assertEquals("私密日记", summary.path("title").asText());
                assertEquals("DIARY", summary.path("articleType").asText());
                assertEquals(created.path("tags"), summary.path("tags"));
                assertFalse(summary.has("categoryId"));
                assertFalse(summary.has("bodyMarkdown"), "列表响应只暴露摘要字段，正文通过详情接口读取");
                assertEquals(0, ok(http.getForEntity(query.replace("tag=Java", "tag=Jav"), JsonNode.class)).path("total").asLong());
                assertEquals(0, ok(http.getForEntity(query.replace("type=DIARY", "type=TECH"), JsonNode.class)).path("total").asLong());
                assertEquals(4, ok(call(author, HttpMethod.POST, path + "/trash", Map.of("version", 3))).path("version").asInt());
                assertEquals(404, http.getForEntity(publicDetail, JsonNode.class).getStatusCode().value());
                assertEquals(0, ok(http.getForEntity(query, JsonNode.class)).path("total").asLong());
                assertEquals(1, ok(call(author, HttpMethod.GET, ADMIN + "?inTrash=true", null)).path("total").asLong());
                var restored = ok(call(author, HttpMethod.POST, path + "/restore", Map.of("version", 4)));
                assertEquals(privateFinal.path("publishedAt"), restored.path("publishedAt"));
                assertEquals(1, ok(http.getForEntity(query, JsonNode.class)).path("total").asLong());
                assertEquals(6, ok(call(author, HttpMethod.POST, path + "/offline", Map.of("version", 5))).path("version").asInt());
                assertEquals(0, ok(http.getForEntity(query, JsonNode.class)).path("total").asLong());
                assertEquals("OFFLINE", jdbc.queryForObject("SELECT status FROM article WHERE id=?", String.class, id));
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
                jdbc.update("DELETE s FROM reader_session s JOIN reader_account r ON r.id=s.reader_id WHERE r.email=?", readerEmail);
                jdbc.update("DELETE FROM reader_account WHERE email=?", readerEmail);
            }
        }
    }

    @Test
    void filtersOwnArticlesByTitleTypeAndVisibilityBeforeCountingAndPagination() {
        String marker = "Review-" + UUID.randomUUID();
        String keyword = "  " + marker.toLowerCase(java.util.Locale.ROOT) + "%_  ";
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                var published = finish(article(author, marker + "%_ 已定稿", "TECH", "PRIVATE", ""), author, "publish");
                var offline = finish(article(author, marker + "%_ 已下线", "TECH", "PRIVATE", ""), author, "publish");
                offline = finish(offline, author, "offline");
                var draft = article(author, marker + "%_ 草稿", "TECH", "PRIVATE", "");
                var removed = finish(article(author, marker + "%_ 回收记录", "TECH", "PRIVATE", ""), author, "trash");
                finish(article(author, marker + "%_ 生活", "LIFE", "PRIVATE", ""), author, "publish");
                finish(article(author, marker + "%_ 公开", "TECH", "PUBLIC", ""), author, "publish");
                finish(article(author, marker + "XYZ 标题不匹配", "TECH", "PRIVATE", marker + "%_"), author, "publish");
                var separateOwner = finish(article(other, marker + "%_ 另一位站主", "TECH", "PRIVATE", ""), other, "publish");

                String filters = "&type=TECH&visibility=PRIVATE";
                var first = searchArticles(author, "shelf=finished" + filters + "&size=1&page=1", keyword);
                var second = searchArticles(author, "shelf=finished" + filters + "&size=1&page=2", keyword);
                var third = searchArticles(author, "shelf=finished" + filters + "&size=1&page=3", keyword);
                assertEquals(2, first.path("total").asInt());
                assertEquals(2, second.path("total").asInt());
                assertEquals(2, third.path("total").asInt());
                assertEquals(1, first.path("items").size());
                assertEquals(1, second.path("items").size());
                assertTrue(third.path("items").isEmpty());
                assertEquals(Set.of(id(published), id(offline)), Set.of(id(first.path("items").get(0)), id(second.path("items").get(0))));
                assertOnly(draft, searchArticles(author, "shelf=drafts" + filters, keyword));
                assertOnly(removed, searchArticles(author, "shelf=trash" + filters, keyword));
                assertOnly(removed, searchArticles(author, "inTrash=true" + filters, keyword));
                assertOnly(separateOwner, searchArticles(other, "shelf=finished" + filters, keyword));
                assertEquals(3, searchArticles(author, "type=TECH&visibility=PRIVATE", keyword).path("total").asInt());
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND owner_id=?", Integer.class,
                        id(separateOwner), author.id()));
                for (String invalid : List.of("shelf=unknown", "shelf=finished&inTrash=true", "type=OTHER", "visibility=OTHER")) {
                    assertEquals(HttpStatus.BAD_REQUEST, call(author, HttpMethod.GET, ADMIN + "?" + invalid, null).getStatusCode());
                }
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id IN (?,?)", author.id(), other.id());
            }
        }
    }

    private HttpHeaders readerSession(String email) {
        String password = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO reader_account(email,nickname,status,password_hash) VALUES(?,?,'ACTIVE',?)",
                email, "测试读者", new BCryptPasswordEncoder().encode(password));
        var login = http.exchange("/api/v1/reader/session", HttpMethod.POST,
                new HttpEntity<>(Map.of("email", email, "password", password), AdminHttpFixture.writeHeaders()), JsonNode.class);
        ok(login);
        String cookie = login.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.COOKIE, cookie.split(";", 2)[0]);
        return headers;
    }

    private JsonNode article(AdminHttpFixture owner, String title, String type, String visibility, String body) {
        return ok(call(owner, HttpMethod.POST, ADMIN, Map.of("title", title, "articleType", type,
                "visibility", visibility, "bodyMarkdown", body)));
    }

    private JsonNode finish(JsonNode source, AdminHttpFixture owner, String action) {
        return ok(call(owner, HttpMethod.POST, ADMIN + "/" + id(source) + "/" + action,
                Map.of("version", source.path("version").asInt())));
    }

    private JsonNode searchArticles(AdminHttpFixture owner, String params, String term) {
        return ok(http.exchange(ADMIN + "?" + params + "&q={term}", HttpMethod.GET,
                new HttpEntity<>(owner.headers()), JsonNode.class, term));
    }

    private static long id(JsonNode article) {
        return article.path("id").asLong();
    }

    private static void assertOnly(JsonNode article, JsonNode result) {
        assertEquals(1, result.path("total").asInt());
        assertEquals(1, result.path("items").size());
        assertEquals(id(article), id(result.path("items").get(0)));
    }

    @Test
    void publicRestoreRechecksMediaAndRollsBackUnusableReference() {
        String key = "content-it-" + UUID.randomUUID();
        try (var author = AdminHttpFixture.create(admins, http)) {
            try {
                jdbc.update("INSERT INTO media_asset(owner_id,object_key,original_name,mime_type,status,visibility) "
                        + "VALUES(?,?, '封面.png','image/png','READY','PUBLIC')", author.id(), key);
                Long mediaId = jdbc.queryForObject("SELECT id FROM media_asset WHERE owner_id=? AND object_key=?",
                        Long.class, author.id(), key);
                var result = ok(call(author, HttpMethod.POST, ADMIN,
                        Map.of("visibility","PUBLIC","title","引用图片","bodyMarkdown","![](/media/" + mediaId + ")")));
                long id = result.path("id").asLong();
                String path = ADMIN + "/" + id;
                ok(call(author, HttpMethod.POST, path + "/publish", Map.of("version", 0)));
                ok(call(author, HttpMethod.POST, path + "/trash", Map.of("version", 1)));
                jdbc.update("UPDATE media_asset SET visibility='PRIVATE' WHERE id=?", mediaId);
                var rejected = call(author, HttpMethod.POST, path + "/restore", Map.of("version", 2));
                assertEquals(400, rejected.getStatusCode().value(), () -> String.valueOf(rejected.getBody()));
                assertEquals("0002", rejected.getBody().path("code").asText());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND version=2 "
                        + "AND deleted_at IS NOT NULL", Integer.class, id));

                // 旧库 TRIM 允许仅含制表符的标题，恢复已发布内容时仍须满足当前发布规则。
                jdbc.update("UPDATE media_asset SET visibility='PUBLIC' WHERE id=?", mediaId);
                jdbc.update("UPDATE article SET title=CHAR(9) WHERE owner_id=? AND id=?", author.id(), id);
                var blankTitle = call(author, HttpMethod.POST, path + "/restore", Map.of("version", 2));
                assertEquals(HttpStatus.BAD_REQUEST, blankTitle.getStatusCode());
                assertEquals("0002", blankTitle.getBody().path("code").asText());
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM article WHERE id=? AND status='PUBLISHED' AND version=2 "
                                + "AND deleted_at IS NOT NULL AND HEX(title)='09'", Integer.class, id));
                assertEquals(404, http.getForEntity("/api/v1/articles/" + result.path("slug").asText(), JsonNode.class)
                        .getStatusCode().value());
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=? AND object_key=?", author.id(), key);
            }
        }
    }

    @Test
    void draftRestoreAcceptsIncompleteContentAndPrivateMediaButRequiresReadyMedia() {
        String key = "draft-it-" + UUID.randomUUID();
        try (var author = AdminHttpFixture.create(admins, http)) {
            try {
                jdbc.update("INSERT INTO media_asset(owner_id,object_key,original_name,mime_type,status) "
                        + "VALUES(?,?, '草稿封面.png','image/png','READY')", author.id(), key);
                long mediaId = jdbc.queryForObject("SELECT id FROM media_asset WHERE owner_id=? AND object_key=?",
                        Long.class, author.id(), key);
                var draft = ok(call(author, HttpMethod.POST, ADMIN, Map.of("visibility", "PUBLIC", "coverMediaId", mediaId)));
                long id = draft.path("id").asLong();
                String path = ADMIN + "/" + id;
                ok(call(author, HttpMethod.POST, path + "/trash", Map.of("version", 0)));
                jdbc.update("UPDATE media_asset SET status='DELETING' WHERE id=?", mediaId);
                var rejected = call(author, HttpMethod.POST, path + "/restore", Map.of("version", 1));
                assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());
                assertEquals("0002", rejected.getBody().path("code").asText());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND version=1 "
                        + "AND deleted_at IS NOT NULL", Integer.class, id));

                jdbc.update("UPDATE media_asset SET status='READY' WHERE id=?", mediaId);
                var restored = ok(call(author, HttpMethod.POST, path + "/restore", Map.of("version", 1)));
                assertEquals("DRAFT", restored.path("status").asText());
                assertEquals(2, restored.path("version").asInt());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND status='DRAFT' "
                        + "AND version=2 AND deleted_at IS NULL AND published_at IS NULL", Integer.class, id));
                assertEquals(HttpStatus.NOT_FOUND, http.getForEntity("/api/v1/articles/" + draft.path("slug").asText(),
                        JsonNode.class).getStatusCode());
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", author.id());
            }
        }
    }

    private ResponseEntity<JsonNode> call(AdminHttpFixture user, HttpMethod method, String path, Object input) {
        return http.exchange(path, method, new HttpEntity<>(input, user.headers()), JsonNode.class);
    }

    private JsonNode ok(ResponseEntity<JsonNode> result) {
        assertEquals(200, result.getStatusCode().value(), () -> String.valueOf(result.getBody()));
        assertNotNull(result.getBody());
        assertEquals("0000", result.getBody().path("code").asText());
        return result.getBody().path("data");
    }
}
