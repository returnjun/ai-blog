package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 真实管理员会话与访客分别通过 HTTP 读写作品、工具和站点设置，并核对数据库。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ShowcaseSettingsHttpIT {
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IAdminUserDao admins;

    private JsonNode call(AdminHttpFixture admin, HttpMethod method, String path, Object body, HttpStatus expected) {
        var headers = admin == null ? AdminHttpFixture.writeHeaders() : admin.headers();
        var response = http.exchange("/api/v1" + path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(expected, response.getStatusCode(), () -> String.valueOf(response.getBody()));
        assertNotNull(response.getBody());
        if (expected.is2xxSuccessful()) assertEquals("0000", response.getBody().path("code").asText());
        if (expected == HttpStatus.BAD_REQUEST) assertEquals("0002", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private JsonNode change(AdminHttpFixture admin, String path, String action, int version, HttpStatus expected) {
        return call(admin, HttpMethod.POST, path + "/" + action, Map.of("version", version), expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"projects", "tools"})
    void publicationTimeFollowsTheEntryAcrossEditingAndRepublication(String section) {
        boolean tool = section.equals("tools");
        String table = tool ? "tool_catalog" : "project";
        String path = "/admin/" + section;
        String slug = "time-" + UUID.randomUUID();
        String detail = "/" + section + "/" + slug;
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            try {
                var fields = new HashMap<String, Object>();
                fields.put("slug", slug);
                fields.put("name", "发布时间记录");
                if (tool) {
                    fields.put("entryUrl", "/tools/formatter");
                    fields.put("visibility", "PUBLIC");
                }
                fields.put("publicationTime", "2020-01-02T00:05:06.123456789+08:00");
                String preset = "2020-01-01T16:05:06.123456Z";
                JsonNode draft = call(admin, HttpMethod.POST, path, fields, HttpStatus.OK);
                long id = draft.path("id").asLong();
                String edit = path + "/" + id;
                assertTrue(draft.path("publishedAt").isNull());
                assertEquals(preset, draft.path("draftPublishedAt").asText());
                call(null, HttpMethod.GET, detail, null, HttpStatus.NOT_FOUND);

                fields.put("version", 0);
                fields.remove("publicationTime");
                JsonNode saved = call(admin, HttpMethod.PUT, edit, fields, HttpStatus.OK);
                assertEquals(preset, saved.path("draftPublishedAt").asText());
                JsonNode live = change(admin, edit, "publish", 1, HttpStatus.OK);
                assertTrue(live.path("draftPublishedAt").isNull());
                assertEquals(preset, live.path("publishedAt").asText());
                assertEquals(preset, call(null, HttpMethod.GET, detail, null, HttpStatus.OK).path("publishedAt").asText());

                fields.put("version", 2);
                for (String invalid : List.of("", "not-a-date", "2020-01-02T00:05:06",
                        "1000-01-01T00:00:00+08:00", Instant.now().plusSeconds(86400).toString())) {
                    fields.put("publicationTime", invalid);
                    call(admin, HttpMethod.PUT, edit, fields, HttpStatus.BAD_REQUEST);
                }
                assertEquals(preset, call(admin, HttpMethod.GET, edit, null, HttpStatus.OK).path("publishedAt").asText());
                String selected = "2019-12-31T23:59:59.654321Z";
                fields.put("publicationTime", selected);
                JsonNode changed = call(admin, HttpMethod.PUT, edit, fields, HttpStatus.OK);
                assertEquals(selected, changed.path("publishedAt").asText());
                call(admin, HttpMethod.PUT, edit, fields, HttpStatus.CONFLICT);
                fields.put("version", 3);
                fields.remove("publicationTime");
                fields.put("name", "旧客户端仅修改标题");
                assertEquals(selected, call(admin, HttpMethod.PUT, edit, fields, HttpStatus.OK).path("publishedAt").asText());
                change(admin, edit, "offline", 4, HttpStatus.OK);
                call(null, HttpMethod.GET, detail, null, HttpStatus.NOT_FOUND);
                assertEquals(selected, change(admin, edit, "publish", 5, HttpStatus.OK).path("publishedAt").asText());
                JsonNode visible = call(null, HttpMethod.GET, detail, null, HttpStatus.OK);
                assertFalse(visible.has("draftPublishedAt"));
                assertEquals(selected, visible.path("publishedAt").asText());
                assertEquals(Instant.parse(selected), jdbc.queryForObject("SELECT published_at FROM " + table
                        + " WHERE id=? AND owner_id=? AND draft_published_at IS NULL AND version=6",
                        LocalDateTime.class, id, admin.id()).toInstant(ZoneOffset.UTC));

                fields.remove("version");
                fields.put("slug", "reset-" + slug);
                fields.put("publicationTime", preset);
                long other = call(admin, HttpMethod.POST, path, fields, HttpStatus.OK).path("id").asLong();
                fields.put("version", 0);
                fields.put("publicationTime", "");
                JsonNode cleared = call(admin, HttpMethod.PUT, path + "/" + other, fields, HttpStatus.OK);
                assertTrue(cleared.path("draftPublishedAt").isNull());
                Instant start = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
                Instant now = Instant.parse(change(admin, path + "/" + other, "publish", 1, HttpStatus.OK)
                        .path("publishedAt").asText());
                Instant end = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class).toInstant(ZoneOffset.UTC);
                assertFalse(now.isBefore(start) || now.isAfter(end));
            } finally {
                jdbc.update("DELETE FROM " + table + " WHERE owner_id=?", admin.id());
            }
        }
    }

    @Test
    void projectDraftVersionPublicationAndRecoveryAreVisibleOverHttp() {
        String slug = "project-" + UUID.randomUUID();
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http);
             AdminHttpFixture other = AdminHttpFixture.create(admins, http)) {
            try {
                JsonNode draft = call(admin, HttpMethod.POST, "/admin/projects", Map.of("slug", slug), HttpStatus.OK);
                long id = draft.path("id").asLong();
                assertTrue(id > 0);
                String path = "/admin/projects/" + id;
                assertEquals("DRAFT", draft.path("status").asText());
                call(other, HttpMethod.GET, path, null, HttpStatus.NOT_FOUND);
                call(null, HttpMethod.GET, "/projects/" + slug, null, HttpStatus.NOT_FOUND);
                change(admin, path, "publish", 0, HttpStatus.BAD_REQUEST);
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM project WHERE id=? AND owner_id=? "
                        + "AND status='DRAFT' AND version=0", Integer.class, id, admin.id()));
                var edit = Map.of("name", "学习作品", "slug", slug, "version", 0, "bodyMarkdown", "技术说明",
                        "techStack", List.of(" Java ", "", "Java", slug), "developmentStage", "DEVELOPING");
                JsonNode edited = call(admin, HttpMethod.PUT, path, edit, HttpStatus.OK);
                assertEquals(2, edited.path("techStack").size());
                assertEquals("Java", edited.path("techStack").get(0).asText());
                call(admin, HttpMethod.PUT, path, edit, HttpStatus.CONFLICT);
                assertEquals(2, change(admin, path, "publish", 1, HttpStatus.OK).path("version").asInt());
                JsonNode visible = call(null, HttpMethod.GET, "/projects/" + slug, null, HttpStatus.OK);
                assertEquals("学习作品", visible.path("name").asText());
                assertFalse(visible.has("version"));
                assertFalse(visible.has("ownerId"));
                JsonNode rows = call(null, HttpMethod.GET, "/projects?tech=" + slug + "&developmentStage=DEVELOPING", null, HttpStatus.OK);
                assertEquals(1, rows.path("total").asInt());
                assertEquals(id, rows.path("items").get(0).path("id").asLong());
                change(admin, path, "trash", 2, HttpStatus.OK);
                call(null, HttpMethod.GET, "/projects/" + slug, null, HttpStatus.NOT_FOUND);
                assertEquals(1, call(admin, HttpMethod.GET, "/admin/projects?inTrash=true", null, HttpStatus.OK).path("total").asInt());
                change(admin, path, "restore", 3, HttpStatus.OK);
                call(null, HttpMethod.GET, "/projects/" + slug, null, HttpStatus.OK);
                change(admin, path, "offline", 4, HttpStatus.OK);
                assertEquals("OFFLINE", jdbc.queryForObject("SELECT status FROM project WHERE id = ? AND owner_id = ?", String.class, id, admin.id()));
            } finally {
                jdbc.update("DELETE FROM project WHERE owner_id = ?", admin.id());
            }
        }
    }

    @Test
    void toolRequiresAnEntryAndExplicitPublicMediaBeforeExposure() {
        String slug = "tool-" + UUID.randomUUID();
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            try {
                jdbc.update("INSERT INTO media_asset (owner_id, object_key, original_name, mime_type, status) "
                        + "VALUES (?, ?, '图标', 'image/png', 'READY')", admin.id(), slug);
                long icon = jdbc.queryForObject("SELECT id FROM media_asset WHERE owner_id = ? AND object_key = ?",
                        Long.class, admin.id(), slug);
                JsonNode draft = call(admin, HttpMethod.POST, "/admin/tools",
                        Map.of("slug", slug, "name", "工具", "iconMediaId", icon), HttpStatus.OK);
                String path = "/admin/tools/" + draft.path("id").asLong();
                change(admin, path, "publish", 0, HttpStatus.BAD_REQUEST);
                call(admin, HttpMethod.PUT, path, Map.of("slug", slug, "name", "工具", "iconMediaId", icon,
                        "entryUrl", "/tools/formatter", "version", 0), HttpStatus.OK);
                change(admin, path, "publish", 1, HttpStatus.OK);
                call(null, HttpMethod.GET, "/tools/" + slug, null, HttpStatus.NOT_FOUND);
                var show = Map.of("slug", slug, "name", "工具", "iconMediaId", icon, "entryUrl", "/tools/formatter",
                        "visibility", "PUBLIC", "version", 2);
                call(admin, HttpMethod.PUT, path, show, HttpStatus.BAD_REQUEST);
                assertEquals(2, call(admin, HttpMethod.GET, path, null, HttpStatus.OK).path("version").asInt());
                jdbc.update("UPDATE media_asset SET visibility = 'PUBLIC' WHERE id = ? AND owner_id = ?", icon, admin.id());
                call(admin, HttpMethod.PUT, path, show, HttpStatus.OK);
                assertEquals("/tools/formatter", call(null, HttpMethod.GET, "/tools/" + slug, null, HttpStatus.OK).path("entryUrl").asText());
                change(admin, path, "trash", 3, HttpStatus.OK);
                jdbc.update("UPDATE media_asset SET visibility = 'PRIVATE' WHERE id = ? AND owner_id = ?", icon, admin.id());
                change(admin, path, "restore", 4, HttpStatus.BAD_REQUEST);
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tool_catalog WHERE id=? AND owner_id=? "
                        + "AND status='PUBLISHED' AND version=4 AND deleted_at IS NOT NULL",
                        Integer.class, draft.path("id").asLong(), admin.id()));
                call(null, HttpMethod.GET, "/tools/" + slug, null, HttpStatus.NOT_FOUND);
            } finally {
                jdbc.update("DELETE FROM tool_catalog WHERE owner_id = ?", admin.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id = ?", admin.id());
            }
        }
    }

    @Test
    void settingsPreserveTypesAndExposeOnlyDisplayKeys() {
        call(null, HttpMethod.GET, "/admin/settings", null, HttpStatus.UNAUTHORIZED);
        String providers = "/admin/settings/storage-providers";
        call(null, HttpMethod.GET, providers, null, HttpStatus.UNAUTHORIZED);
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            JsonNode original = call(admin, HttpMethod.GET, "/admin/settings", null, HttpStatus.OK);
            assertEquals("LOCAL", original.path("media_default_storage").asText());
            JsonNode available = call(admin, HttpMethod.GET, providers, null, HttpStatus.OK);
            assertEquals("本地存储", available.path("LOCAL").asText());
            assertFalse(available.has("COS"));
            int before = original.path("page_size").intValue();
            int next = before == 17 ? 18 : 17;
            try {
                JsonNode updated = call(admin, HttpMethod.PUT, "/admin/settings/page_size", Map.of("value", next), HttpStatus.OK);
                assertEquals(next, updated.path("page_size").intValue());
                assertEquals("INTEGER", jdbc.queryForObject("SELECT JSON_TYPE(setting_value) FROM site_setting WHERE setting_key='page_size'", String.class));
                JsonNode display = call(null, HttpMethod.GET, "/settings", null, HttpStatus.OK);
                assertEquals(next, display.path("page_size").intValue());
                assertFalse(display.has("media_default_storage"));
                call(admin, HttpMethod.PUT, "/admin/settings/page_size", Map.of("value", "17"), HttpStatus.BAD_REQUEST);
                call(admin, HttpMethod.PUT, "/admin/settings/site_timezone", Map.of("value", "Unknown/Zone"), HttpStatus.BAD_REQUEST);
                call(admin, HttpMethod.PUT, "/admin/settings/media_default_storage", Map.of("value", "COS"), HttpStatus.BAD_REQUEST);
                assertEquals("LOCAL", jdbc.queryForObject("SELECT JSON_UNQUOTE(setting_value) "
                        + "FROM site_setting WHERE setting_key='media_default_storage'", String.class));
                call(admin, HttpMethod.PUT, "/admin/settings/unknown", Map.of("value", 1), HttpStatus.BAD_REQUEST);
            } finally {
                // 将本站在测试开始时的分页值原样恢复。
                jdbc.update("UPDATE site_setting SET setting_value = CAST(? AS JSON) WHERE setting_key = 'page_size'", Integer.toString(before));
            }
        }
    }
}
