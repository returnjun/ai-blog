package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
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

    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IAdminUserDao admins;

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
    }

    @Test
    void publishedPublicPageHasOnlyPublicFieldsAndPreservesTypes() {
        createOwner();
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
                                    cover_media_id, tags, content_date, published_at, status, visibility)
                VALUES (?, ?, 'PAGE', '关于我', '个人简介', ?, ?, JSON_ARRAY(?, ?),
                        '2026-11-25', '2026-11-24 17:23:45.123456', 'PUBLISHED', 'PUBLIC')
                """, owner.getId(), token, markdown, coverId, "中文", quotedTag);
        Long articleId = jdbc.queryForObject("""
                SELECT id FROM article WHERE owner_id = ? AND slug = ? AND status = 'PUBLISHED'
                        AND visibility = 'PUBLIC' AND deleted_at IS NULL
                """, Long.class, owner.getId(), token);

        ResponseEntity<JsonNode> response = http.getForEntity(PATH, JsonNode.class, token);
        JsonNode data = assertResponse(response, HttpStatus.OK, "0000").path("data");
        Set<String> actualFields = new HashSet<>();
        data.fieldNames().forEachRemaining(actualFields::add);
        assertEquals(Set.of("id", "slug", "articleType", "title", "summary", "bodyMarkdown",
                "coverMediaId", "tags", "contentDate", "publishedAt", "updatedAt", "seo", "seriesId", "seriesName"), actualFields);
        assertTrue(data.path("seriesId").isNull());
        assertTrue(data.path("seriesName").isNull());
        assertTrue(data.path("seo").isNull());
        assertEquals(jdbc.queryForObject("SELECT updated_at FROM article WHERE id=?", LocalDateTime.class, articleId)
                .toInstant(ZoneOffset.UTC), Instant.parse(data.path("updatedAt").asText()));
        assertTrue(data.path("id").isIntegralNumber());
        assertEquals(articleId.longValue(), data.path("id").longValue());
        assertEquals(token, data.path("slug").textValue());
        assertEquals("PAGE", data.path("articleType").textValue());
        assertEquals("关于我", data.path("title").textValue());
        assertEquals("个人简介", data.path("summary").textValue());
        assertEquals(markdown, data.path("bodyMarkdown").textValue());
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
    void publishedDateUsesSiteMidnightsAndKeepsCountsConsistentAcrossFiltersAndPages() {
        createOwner();
        ZoneId zone = ZoneId.of(jdbc.queryForObject(
                "SELECT JSON_UNQUOTE(setting_value) FROM site_setting WHERE setting_key = 'site_timezone'", String.class));
        LocalDate day = LocalDate.of(2024, 2, 29);
        LocalDateTime start = day.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime next = day.plusDays(1).atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        insertDatedArticle("earlier", "TECH", "PUBLIC", start.minusNanos(1000));
        insertDatedArticle("first", "TECH", "PUBLIC", start);
        insertDatedArticle("last", "TECH", "PUBLIC", next.minusNanos(1000));
        insertDatedArticle("later", "TECH", "PUBLIC", next);
        insertDatedArticle("private", "TECH", "PRIVATE", start);
        insertDatedArticle("page", "PAGE", "PUBLIC", start);
        insertDatedArticle("life", "LIFE", "PUBLIC", start);

        String all = "/api/v1/articles?keyword=" + token;
        String onDay = all + "&publishedDate=" + day;
        String filtered = onDay + "&type=TECH&tag=Java&size=1";
        assertEquals(5, list(all).path("total").asInt());
        assertEquals(3, list(onDay).path("total").asInt());
        assertEquals(1, list(onDay + "&type=PAGE").path("total").asInt());
        assertEquals(0, list(onDay + "&tag=Jav").path("total").asInt());
        assertEquals(0, list(onDay.replace(token, token + "-missing")).path("total").asInt());
        assertEquals(0, list(all + "&publishedDate=2019-02-10").path("total").asInt());
        for (int page = 1; page <= 3; page++) {
            JsonNode result = list(filtered + "&page=" + page);
            assertEquals(2, result.path("total").asInt());
            JsonNode items = result.path("items");
            assertEquals(page == 3 ? 0 : 1, items.size());
            if (page < 3) assertEquals(token + (page == 1 ? "-last" : "-first"), items.get(0).path("slug").asText());
        }
    }

    private void insertDatedArticle(String suffix, String type, String visibility, LocalDateTime publishedAt) {
        jdbc.update("""
                INSERT INTO article(owner_id, slug, article_type, title, tags, content_date,
                                    published_at, status, visibility)
                VALUES (?, ?, ?, ?, JSON_ARRAY('Java'), '2019-02-10', ?, 'PUBLISHED', ?)
                """, owner.getId(), token + "-" + suffix, type, "archive " + token, publishedAt, visibility);
    }

    private JsonNode list(String url) {
        return assertResponse(http.getForEntity(url, JsonNode.class), HttpStatus.OK, "0000").path("data");
    }

    @Test
    void invalidPublishedDatesDoNotFallBackToAnUnfilteredList() {
        for (String invalid : List.of("", "2023-02-29", "2024-02-30", "2024-13-01", "2024-2-09",
                "2024-01-01T00:00:00Z", "0999-12-31", "2024-01-01 ")) {
            assertResponse(http.getForEntity("/api/v1/articles?publishedDate={date}", JsonNode.class, invalid),
                    HttpStatus.BAD_REQUEST, "0002");
        }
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
