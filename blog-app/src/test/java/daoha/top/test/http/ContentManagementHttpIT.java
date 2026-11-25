package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 两个真实账号通过 HTTP 编辑、发布和回收文章；SQL 查询独立核对提交与回滚。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContentManagementHttpIT {
    private static final String ADMIN = "/api/v1/admin/articles";
    private static final String CATEGORIES = "/api/v1/admin/categories";
    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void privateDiaryExplicitPublicationOwnershipAndRecycle() {
        String slug = "it-" + UUID.randomUUID();
        String publicDetail = "/api/v1/articles/" + slug;
        try (var author = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                assertEquals(401, http.getForEntity(ADMIN, JsonNode.class).getStatusCode().value());
                JsonNode category = ok(call(author, HttpMethod.POST, CATEGORIES,
                        Map.of("name", slug, "slug", slug, "sortOrder", 7)));
                long categoryId = category.path("id").asLong();
                assertEquals(409, call(author, HttpMethod.POST, CATEGORIES,
                        Map.of("name", slug, "slug", slug)).getStatusCode().value());
                Map<String, Object> draft = new HashMap<>(Map.of("slug", slug, "articleType", "DIARY",
                        "title", "私密日记", "categoryId", categoryId, "visibility", "PRIVATE",
                        "tags", List.of(" Java ", "Java", "", "日记"), "bodyMarkdown", "第一次编辑"));
                var created = ok(call(author, HttpMethod.POST, ADMIN, draft));
                long id = created.path("id").asLong();
                String path = ADMIN + "/" + id;
                assertEquals(0, created.path("version").asInt());
                assertEquals(2, created.path("tags").size());
                assertEquals("Java", created.path("tags").get(0).asText());
                assertEquals("DRAFT", created.path("status").asText());
                assertEquals(404, call(other, HttpMethod.GET, path, null).getStatusCode().value());
                assertEquals(404, call(other, HttpMethod.POST, path + "/publish", Map.of("version", 0)).getStatusCode().value());
                assertEquals(409, call(author, HttpMethod.DELETE, CATEGORIES + "/" + categoryId, null).getStatusCode().value());
                draft.put("version", 0);
                draft.put("bodyMarkdown", "明确保存后展示的内容");
                assertEquals(1, ok(call(author, HttpMethod.PUT, path + "/autosave", draft)).path("version").asInt());
                assertEquals(409, call(author, HttpMethod.PUT, path, draft).getStatusCode().value());
                var privateFinal = ok(call(author, HttpMethod.POST, path + "/publish", Map.of("version", 1)));
                assertEquals("PUBLISHED", privateFinal.path("status").asText());
                assertEquals(404, http.getForEntity(publicDetail, JsonNode.class).getStatusCode().value());
                draft.put("version", 2);
                draft.put("visibility", "PUBLIC");
                assertEquals(409, call(author, HttpMethod.PUT, path + "/autosave", draft).getStatusCode().value());
                assertEquals(3, ok(call(author, HttpMethod.PUT, path, draft)).path("version").asInt());
                assertEquals("明确保存后展示的内容", ok(http.getForEntity(publicDetail, JsonNode.class)).path("bodyMarkdown").asText());
                String query = "/api/v1/articles?type=DIARY&tag=Java&categoryId=" + categoryId;
                var publicList = ok(http.getForEntity(query, JsonNode.class));
                assertEquals(1, publicList.path("total").asLong());
                var summary = publicList.path("items").get(0);
                assertEquals(id, summary.path("id").asLong());
                assertEquals("私密日记", summary.path("title").asText());
                assertFalse(summary.has("bodyMarkdown"), "列表响应只暴露摘要字段，正文通过详情接口读取");
                assertEquals(0, ok(http.getForEntity(query.replace("tag=Java", "tag=Jav"), JsonNode.class)).path("total").asLong());
                assertTrue(ok(http.getForEntity("/api/v1/categories", JsonNode.class)).findValuesAsText("slug").contains(slug));
                assertEquals(4, ok(call(author, HttpMethod.POST, path + "/trash", Map.of("version", 3))).path("version").asInt());
                assertEquals(404, http.getForEntity(publicDetail, JsonNode.class).getStatusCode().value());
                assertEquals(1, ok(call(author, HttpMethod.GET, ADMIN + "?inTrash=true", null)).path("total").asLong());
                var restored = ok(call(author, HttpMethod.POST, path + "/restore", Map.of("version", 4)));
                assertEquals(privateFinal.path("publishedAt"), restored.path("publishedAt"));
                assertEquals(6, ok(call(author, HttpMethod.POST, path + "/offline", Map.of("version", 5))).path("version").asInt());
                assertFalse(ok(http.getForEntity("/api/v1/categories", JsonNode.class)).findValuesAsText("slug").contains(slug));
                assertEquals("OFFLINE", jdbc.queryForObject("SELECT status FROM article WHERE id=?", String.class, id));

                assertEquals(200, call(author, HttpMethod.PUT, CATEGORIES + "/" + categoryId,
                        Map.of("slug", slug, "name", "新名称-" + slug, "sortOrder", 1)).getStatusCode().value());
                jdbc.update("DELETE FROM article WHERE id=? AND owner_id=?", id, author.id());
                assertEquals(200, call(author, HttpMethod.DELETE, CATEGORIES + "/" + categoryId, null).getStatusCode().value());
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
                jdbc.update("DELETE FROM category WHERE slug=?", slug);
            }
        }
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
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM article WHERE id=? AND version=2 AND deleted_at IS NOT NULL", Integer.class, id));
                assertEquals(404, http.getForEntity("/api/v1/articles/" + result.path("slug").asText(), JsonNode.class)
                        .getStatusCode().value());
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=? AND object_key=?", author.id(), key);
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
