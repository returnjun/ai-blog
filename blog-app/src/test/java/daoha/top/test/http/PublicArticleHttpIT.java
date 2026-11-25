package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.ICategoryDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
import daoha.top.infrastructure.dao.po.CategoryPO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 HTTP 连接与请求线程使用独立数据库连接，测试数据先提交，再按本次生成的主键清理。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PublicArticleHttpIT {
    private static final Logger LOG = LoggerFactory.getLogger(PublicArticleHttpIT.class);
    private static final String PATH = "/api/v1/articles/{slug}";
    private final String token = "http-" + UUID.randomUUID();
    private final AdminUserPO owner = new AdminUserPO();
    private final CategoryPO category = new CategoryPO();

    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IAdminUserDao admins;
    @Autowired private ICategoryDao categories;

    private void createOwner() {
        owner.setUsername(token);
        owner.setPasswordHash(jdbc.queryForObject("SELECT SHA2(UUID(), 256)", String.class));
        owner.setStatus("DISABLED");
        admins.insert(owner);
    }

    @AfterEach
    void removeOwnedRows() {
        if (owner.getId() != null) {
            jdbc.update("DELETE FROM article WHERE owner_id = ?", owner.getId());
            jdbc.update("DELETE FROM media_asset WHERE owner_id = ?", owner.getId());
            jdbc.update("DELETE FROM admin_user WHERE id = ? AND username = ?", owner.getId(), token);
        }
        if (category.getId() != null) {
            jdbc.update("DELETE FROM category WHERE id = ? AND slug = ?", category.getId(), token);
        }
    }

    @Test
    void publishedPublicPageHasOnlyPublicFieldsAndPreservesTypes() {
        createOwner();
        category.setSlug(token);
        category.setName(token);
        categories.insert(category);
        jdbc.update("""
                INSERT INTO media_asset(owner_id, object_key, original_name, mime_type, status, visibility)
                VALUES (?, ?, '封面.png', 'image/png', 'READY', 'PUBLIC')
                """, owner.getId(), token);
        Long coverId = jdbc.queryForObject("SELECT id FROM media_asset WHERE owner_id = ? AND object_key = ?",
                Long.class, owner.getId(), token);
        String markdown = "# 关于我\n\n你好，世界。";
        String quotedTag = "包含 \"引号\"";
        jdbc.update("""
                INSERT INTO article(owner_id, slug, article_type, title, summary, body_markdown,
                                    category_id, cover_media_id, tags, content_date, published_at, status, visibility)
                VALUES (?, ?, 'PAGE', '关于我', '个人简介', ?, ?, ?, JSON_ARRAY(?, ?),
                        '2026-11-25', '2026-11-24 17:23:45.123456', 'PUBLISHED', 'PUBLIC')
                """, owner.getId(), token, markdown, category.getId(), coverId, "中文", quotedTag);
        Long articleId = jdbc.queryForObject("""
                SELECT id FROM article WHERE owner_id = ? AND slug = ? AND status = 'PUBLISHED'
                        AND visibility = 'PUBLIC' AND deleted_at IS NULL
                """, Long.class, owner.getId(), token);

        ResponseEntity<JsonNode> response = http.getForEntity(PATH, JsonNode.class, token);
        JsonNode data = assertResponse(response, HttpStatus.OK, "0000").path("data");
        Set<String> actualFields = new HashSet<>();
        data.fieldNames().forEachRemaining(actualFields::add);
        assertEquals(Set.of("id", "slug", "articleType", "title", "summary", "bodyMarkdown", "categoryId",
                "coverMediaId", "tags", "contentDate", "publishedAt"), actualFields);
        assertTrue(data.path("id").isIntegralNumber());
        assertEquals(articleId.longValue(), data.path("id").longValue());
        assertEquals(token, data.path("slug").textValue());
        assertEquals("PAGE", data.path("articleType").textValue());
        assertEquals("关于我", data.path("title").textValue());
        assertEquals("个人简介", data.path("summary").textValue());
        assertEquals(markdown, data.path("bodyMarkdown").textValue());
        assertEquals(category.getId().longValue(), data.path("categoryId").longValue());
        assertEquals(coverId.longValue(), data.path("coverMediaId").longValue());
        JsonNode tags = data.path("tags");
        assertTrue(tags.isArray());
        assertEquals(2, tags.size());
        assertEquals("中文", tags.get(0).textValue());
        assertEquals(quotedTag, tags.get(1).textValue());
        assertEquals("2026-11-25", data.path("contentDate").textValue());
        String publishedAt = data.path("publishedAt").textValue();
        assertTrue(publishedAt.endsWith("Z"));
        assertEquals(Instant.parse("2026-11-24T17:23:45.123456Z"), Instant.parse(publishedAt));
        LOG.info("公开文章实测，MySQL id={}，GET /api/v1/articles/{} -> {}，类型={}，标签={}，发布时间={}",
                articleId, token, response.getStatusCode().value(), data.get("articleType"), tags, publishedAt);
    }

    @Test
    void privateDraftOfflineAndDeletedMatchTheMissingArticleResponse() {
        createOwner();
        String[][] hiddenCases = {
                {"private", "PUBLISHED", "PRIVATE"},
                {"draft", "DRAFT", "PUBLIC"},
                {"offline", "OFFLINE", "PUBLIC"},
                {"deleted", "PUBLISHED", "PUBLIC"}
        };
        JsonNode missing = assertResponse(http.getForEntity(PATH, JsonNode.class, token + "-missing"),
                HttpStatus.NOT_FOUND, "0404");
        assertFalse(missing.hasNonNull("data"));
        for (String[] hidden : hiddenCases) {
            String slug = token + "-" + hidden[0];
            jdbc.update("""
                    INSERT INTO article(owner_id, slug, article_type, title, status, visibility, published_at, deleted_at)
                    VALUES (?, ?, 'TECH', '非公开测试文章', ?, ?, UTC_TIMESTAMP(6), IF(?, UTC_TIMESTAMP(6), NULL))
                    """, owner.getId(), slug, hidden[1], hidden[2], "deleted".equals(hidden[0]));
            JsonNode result = assertResponse(http.getForEntity(PATH, JsonNode.class, slug),
                    HttpStatus.NOT_FOUND, "0404");
            assertEquals(missing, result, hidden[0]);
        }
        LOG.info("公开文章实测，私密、草稿、下线、回收站和不存在的文章均返回 HTTP 404，code=0404");
    }

    @Test
    void invalidSlugsReturnBadRequest() {
        for (String slug : List.of("WrongCase", "bad--slug", "a".repeat(161))) {
            JsonNode result = assertResponse(http.getForEntity(PATH, JsonNode.class, slug),
                    HttpStatus.BAD_REQUEST, "0002");
            assertFalse(result.hasNonNull("data"));
        }
    }

    private JsonNode assertResponse(ResponseEntity<JsonNode> response, HttpStatus expectedStatus, String code) {
        assertEquals(expectedStatus, response.getStatusCode(), () -> String.valueOf(response.getBody()));
        JsonNode body = response.getBody();
        assertNotNull(body);
        assertEquals(code, body.path("code").textValue());
        assertTrue(body.path("info").isTextual());
        assertFalse(body.path("info").textValue().isBlank());
        return body;
    }
}
