package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** HTTP multipart、真实磁盘与 MySQL 的联测。临时上传目录由 JUnit 清理。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MediaLibraryHttpIT {
    private static final String ADMIN = "/api/v1/admin/media";

    @TempDir
    static Path uploads;
    @DynamicPropertySource
    static void mediaStorage(DynamicPropertyRegistry properties) {
        properties.add("personal-site.upload-dir", () -> uploads.toString());
    }

    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void uploadDownloadVisibilityAndReferencedDeletion() throws Exception {
        var image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0x224466);
        var encoded = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", encoded));
        byte[] bytes = encoded.toByteArray();
        try (var owner = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                JsonNode record = upload(owner, "image.png", MediaType.IMAGE_PNG, bytes);
                long id = record.path("id").asLong();
                String adminPath = ADMIN + "/" + id;
                assertEquals("READY", record.path("status").asText());
                assertEquals("PRIVATE", record.path("visibility").asText());
                assertEquals("image/png", record.path("mime").asText());
                assertEquals(bytes.length, record.path("size").asLong());
                String key = jdbc.queryForObject("SELECT object_key FROM media_asset WHERE owner_id=? AND id=?", String.class, owner.id(), id);
                Path file = uploads.resolve(key);
                assertArrayEquals(bytes, Files.readAllBytes(file));
                assertEquals(404, read(id, null).getStatusCode().value());
                assertEquals(404, read(id, other).getStatusCode().value());
                var ownDownload = read(id, owner);
                assertEquals(200, ownDownload.getStatusCode().value());
                assertTrue(ownDownload.getHeaders().getContentDisposition().isInline());
                assertArrayEquals(bytes, ownDownload.getBody());
                assertEquals(404, action(other, HttpMethod.PUT, adminPath + "/visibility",
                        Map.of("visibility", "PUBLIC")).getStatusCode().value());
                assertEquals(404, action(other, HttpMethod.DELETE, adminPath, null).getStatusCode().value());
                assertEquals(0, ok(action(other, HttpMethod.GET, ADMIN, null)).path("total").asLong());
                assertEquals(1, ok(action(owner, HttpMethod.GET, ADMIN, null)).path("total").asLong());

                assertEquals("PUBLIC", ok(action(owner, HttpMethod.PUT, adminPath + "/visibility",
                        Map.of("visibility", "PUBLIC"))).path("visibility").asText());
                assertArrayEquals(bytes, read(id, null).getBody());

                // 已有头像或私密回收站正文引用时，删除请求应保持文件可用。
                jdbc.update("UPDATE admin_user SET avatar_media_id=? WHERE id=?", id, other.id());
                assertEquals(409, action(owner, HttpMethod.DELETE, adminPath, null).getStatusCode().value());
                jdbc.update("UPDATE admin_user SET avatar_media_id=NULL WHERE id=?", other.id());
                String slug = "media-it-" + UUID.randomUUID();
                jdbc.update("INSERT INTO article(owner_id,slug,article_type,body_markdown,deleted_at) "
                        + "VALUES(?,?,'DIARY',?,UTC_TIMESTAMP(6))", owner.id(), slug, "![图](/media/" + id + ")");
                assertEquals(409, action(owner, HttpMethod.DELETE, adminPath, null).getStatusCode().value());
                assertArrayEquals(bytes, Files.readAllBytes(file));

                // 兼容已标记删除后由历史写入方补入正文引用的情况：重试同样必须先复核再移除文件。
                jdbc.update("UPDATE media_asset SET status='DELETING' WHERE id=? AND owner_id=?", id, owner.id());
                assertEquals(409, action(owner, HttpMethod.DELETE, adminPath, null).getStatusCode().value());
                assertTrue(Files.exists(file));
                jdbc.update("DELETE FROM article WHERE owner_id=? AND slug=?", owner.id(), slug);
                assertEquals(200, action(owner, HttpMethod.DELETE, adminPath, null).getStatusCode().value());
                assertFalse(Files.exists(file));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM media_asset WHERE id=?", Integer.class, id));
                assertEquals(404, read(id, null).getStatusCode().value());
            } finally {
                jdbc.update("UPDATE admin_user SET avatar_media_id=NULL WHERE id=?", other.id());
                jdbc.update("DELETE FROM article WHERE owner_id=?", owner.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    @Test
    void disabledCloudProviderCannotReadOrDeleteLocalFileWithSameKey() throws Exception {
        byte[] bytes = "本地文件内容".getBytes(StandardCharsets.UTF_8);
        try (var owner = AdminHttpFixture.create(admins, http)) {
            try {
                long localId = upload(owner, "local.txt", MediaType.TEXT_PLAIN, bytes).path("id").asLong();
                String key = jdbc.queryForObject("SELECT object_key FROM media_asset WHERE id=? "
                        + "AND storage_provider='LOCAL' AND bucket IS NULL", String.class, localId);
                // 对象键只在各自的存储类型和桶内唯一，迁移前留下的 COS 记录完全合法。
                jdbc.update("INSERT INTO media_asset(owner_id,storage_provider,bucket,object_key,original_name,"
                        + "mime_type,status,visibility) VALUES(?,'COS','legacy-bucket',?,'cloud.txt',"
                        + "'text/plain','READY','PUBLIC')", owner.id(), key);
                long cloudId = jdbc.queryForObject("SELECT id FROM media_asset WHERE owner_id=? "
                        + "AND storage_provider='COS' AND object_key=?", Long.class, owner.id(), key);
                var download = http.getForEntity("/media/" + cloudId, JsonNode.class);
                assertEquals(HttpStatus.CONFLICT, download.getStatusCode());
                assertEquals("0409", download.getBody().path("code").asText());
                var deletion = action(owner, HttpMethod.DELETE, ADMIN + "/" + cloudId, null);
                assertEquals(HttpStatus.CONFLICT, deletion.getStatusCode());
                assertEquals("0409", deletion.getBody().path("code").asText());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM media_asset WHERE id=? AND "
                        + "storage_provider='COS' AND bucket='legacy-bucket' AND object_key=? AND status='READY'",
                        Integer.class, cloudId, key));
                // 无法公开读取的引用是可编辑的输入错误；管理员可沿用原版本修改草稿。
                String slug = "cos-it-" + UUID.randomUUID();
                String body = "[附件](/media/" + cloudId + ")";
                var draft = ok(action(owner, HttpMethod.POST, "/api/v1/admin/articles",
                        Map.of("slug", slug, "title", "云存储附件", "bodyMarkdown", body, "visibility", "PUBLIC")));
                long articleId = draft.path("id").asLong();
                String articlePath = "/api/v1/admin/articles/" + articleId;
                var publish = action(owner, HttpMethod.POST, articlePath + "/publish", Map.of("version", 0));
                assertEquals(HttpStatus.BAD_REQUEST, publish.getStatusCode());
                assertEquals("0002", publish.getBody().path("code").asText());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND owner_id=? "
                                + "AND status='DRAFT' AND visibility='PUBLIC' AND version=0 AND published_at IS NULL",
                        Integer.class, articleId, owner.id()));
                String publicPath = "/api/v1/articles/" + slug;
                assertEquals(HttpStatus.NOT_FOUND, http.getForEntity(publicPath, JsonNode.class).getStatusCode());

                ok(action(owner, HttpMethod.PUT, articlePath, Map.of("slug", slug, "articleType", "TECH",
                        "title", "云存储附件", "bodyMarkdown", body, "visibility", "PRIVATE", "version", 0)));
                var privateFinal = ok(action(owner, HttpMethod.POST, articlePath + "/publish", Map.of("version", 1)));
                assertEquals("PUBLISHED", privateFinal.path("status").asText());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE id=? AND status='PUBLISHED' "
                        + "AND visibility='PRIVATE' AND version=2 AND body_markdown=?", Integer.class, articleId, body));
                assertEquals(HttpStatus.NOT_FOUND, http.getForEntity(publicPath, JsonNode.class).getStatusCode());

                assertArrayEquals(bytes, Files.readAllBytes(uploads.resolve(key)));
                assertArrayEquals(bytes, read(localId, owner).getBody());
                ok(action(owner, HttpMethod.DELETE, ADMIN + "/" + localId, null));
                assertFalse(Files.exists(uploads.resolve(key)));
            } finally {
                jdbc.update("DELETE FROM article WHERE owner_id=?", owner.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    @Test
    void unrecognizedContentDownloadsAsAttachmentRegardlessOfDeclaredType() {
        try (var owner = AdminHttpFixture.create(admins, http)) {
            byte[] text = "<p>普通 HTML 文档</p>".getBytes(StandardCharsets.UTF_8);
            try {
                long id = upload(owner, "document.png", MediaType.IMAGE_PNG, text).path("id").asLong();
                var object = read(id, owner);
                assertEquals(200, object.getStatusCode().value());
                assertEquals(MediaType.APPLICATION_OCTET_STREAM, object.getHeaders().getContentType());
                assertTrue(object.getHeaders().getContentDisposition().isAttachment());
                assertEquals("nosniff", object.getHeaders().getFirst("X-Content-Type-Options"));
                assertArrayEquals(text, object.getBody());
                assertEquals(200, action(owner, HttpMethod.DELETE, ADMIN + "/" + id, null).getStatusCode().value());
            } finally {
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    private JsonNode upload(AdminHttpFixture user, String filename, MediaType declaredType, byte[] bytes) {
        var resource = new ByteArrayResource(bytes) {
            @Override public String getFilename() { return filename; }
        };
        var fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(declaredType);
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("file", new HttpEntity<>(resource, fileHeaders));
        HttpHeaders requestHeaders = user.headers();
        requestHeaders.setContentType(MediaType.MULTIPART_FORM_DATA);
        return ok(http.exchange(ADMIN, HttpMethod.POST, new HttpEntity<>(body, requestHeaders), JsonNode.class));
    }

    private ResponseEntity<byte[]> read(long id, AdminHttpFixture user) {
        HttpHeaders headers = user == null ? new HttpHeaders() : user.headers();
        return http.exchange("/media/" + id, HttpMethod.GET, new HttpEntity<Void>(headers), byte[].class);
    }

    private ResponseEntity<JsonNode> action(AdminHttpFixture user, HttpMethod method, String uri, Object body) {
        return http.exchange(uri, method, new HttpEntity<>(body, user.headers()), JsonNode.class);
    }

    private JsonNode ok(ResponseEntity<JsonNode> result) {
        assertEquals(200, result.getStatusCode().value(), () -> String.valueOf(result.getBody()));
        assertNotNull(result.getBody());
        assertEquals("0000", result.getBody().path("code").asText());
        return result.getBody().path("data");
    }
}
