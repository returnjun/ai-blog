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
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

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
                jdbc.update("UPDATE article SET body_markdown=? WHERE owner_id=? AND slug=?",
                        "![外链](https://cdn.example.org/media/"+id+")", owner.id(), slug);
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

    private byte[] tone() throws Exception {
        var wave = new ByteArrayOutputStream();
        byte[] samples = new byte[8000];
        for (int i = 0; i < samples.length; i++) samples[i] = (byte) (127 * Math.sin(2 * Math.PI * 440 * i / 8000));
        try (var audio = new AudioInputStream(new ByteArrayInputStream(samples),
                new AudioFormat(8000, 8, 1, true, false), samples.length)) {
            AudioSystem.write(audio, AudioFileFormat.Type.WAVE, wave);
        }
        return wave.toByteArray();
    }

    @Test
    void playlistPrivacyRevokesScheduledAudioDisclosureOnlyWhenThePlaylistSaveCommits() throws Exception {
        String playlist = "/api/v1/admin/music";
        String articles = "/api/v1/admin/articles";
        try (var owner = AdminHttpFixture.create(admins, http)) {
            try {
                long id = upload(owner, playlist + "/upload", "试音.wav", MediaType.APPLICATION_OCTET_STREAM,
                        tone()).required("id").asLong();
                var schedule = Map.of("slug", "audio-" + UUID.randomUUID(), "articleType", "TECH",
                        "title", "预约试音", "bodyMarkdown", "[试听](/media/" + id + ")", "visibility", "PUBLIC",
                        "publicationTime", Instant.now().plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS).toString(),
                        "publicMedia", List.of(id));
                var draft = ok(action(owner, HttpMethod.POST, articles + "/schedule", schedule));
                String article = articles + "/" + draft.required("id").asLong();
                var songs = List.of(Map.of("mediaId", id, "title", "试音", "artist", "邮局"));
                var makePrivate = Map.of(Long.toString(id), "PRIVATE");
                ok(action(owner, HttpMethod.PUT, playlist, Map.of("version", 0, "tracks", songs,
                        "visibilityChanges", Map.of(Long.toString(id), "PUBLIC"))));
                // 过期版本无法提交，音频权限和原定时授权也必须一起回滚。
                assertEquals(409, action(owner, HttpMethod.PUT, playlist, Map.of("version", 0, "tracks", songs,
                        "visibilityChanges", makePrivate)).getStatusCode().value());
                assertEquals(200, read(id, null).getStatusCode().value());
                assertFalse(ok(action(owner, HttpMethod.GET, article, null)).required("scheduleFailed").asBoolean());

                ok(action(owner, HttpMethod.PUT, playlist, Map.of("version", 1, "tracks", songs,
                        "visibilityChanges", makePrivate)));
                assertEquals(404, read(id, null).getStatusCode().value());
                var failed = ok(action(owner, HttpMethod.GET, article, null));
                assertTrue(failed.required("scheduleFailed").asBoolean());
                assertEquals(draft.required("version").asInt() + 1, failed.required("version").asInt());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? "
                        + "AND schedule_failed AND scheduled_media IS NULL AND status='DRAFT'", Integer.class, owner.id()));
            } finally {
                jdbc.update("DELETE FROM site_setting WHERE setting_key=?", "music.playlist." + owner.id());
                jdbc.update("DELETE FROM article WHERE owner_id=?", owner.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    @Test
    void playlistRespectsOwnershipVisibilityVersionAndByteRanges() throws Exception {
        String playlist = "/api/v1/admin/music";
        byte[] wave = tone();
        try (var owner = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                long id = upload(owner, playlist + "/upload", "试音.wav", MediaType.APPLICATION_OCTET_STREAM,
                        wave).path("id").asLong();
                assertEquals(404, read(id, null).getStatusCode().value());
                var songs = List.of(Map.of("mediaId", id, "title", "试音", "artist", "邮局"));
                var request = Map.of("version", 0, "tracks", songs, "visibilityChanges", Map.of(Long.toString(id), "PUBLIC"));
                assertEquals(400, action(other, HttpMethod.PUT, playlist, request).getStatusCode().value());
                var saved = ok(action(owner, HttpMethod.PUT, playlist, request));
                assertEquals(1, saved.path("version").asLong());
                assertEquals(saved, ok(action(owner, HttpMethod.GET, playlist, null)));
                assertTrue(ok(http.getForEntity("/api/v1/music", JsonNode.class)).findValues("mediaId").stream()
                        .anyMatch(value -> value.asLong() == id));
                var range = new HttpHeaders();
                range.setRange(List.of(HttpRange.createByteRange(128, 800)));
                var part = http.exchange("/media/" + id, HttpMethod.GET, new HttpEntity<Void>(range), byte[].class);
                assertEquals(206, part.getStatusCode().value());
                assertEquals("bytes 128-800/" + wave.length, part.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE));
                assertArrayEquals(Arrays.copyOfRange(wave, 128, 801), part.getBody());
                assertEquals(409, action(owner, HttpMethod.DELETE, ADMIN + "/" + id, null).getStatusCode().value());
                ok(action(owner, HttpMethod.PUT, ADMIN + "/" + id + "/visibility", Map.of("visibility", "PRIVATE")));
                assertEquals(409, action(owner, HttpMethod.PUT, playlist, request).getStatusCode().value());
                assertEquals(404, read(id, null).getStatusCode().value());
                assertTrue(ok(http.getForEntity("/api/v1/music", JsonNode.class)).findValues("mediaId").stream()
                        .noneMatch(value -> value.asLong() == id));
                ok(action(owner, HttpMethod.PUT, playlist, Map.of("version", 1, "tracks", List.of())));
                ok(action(owner, HttpMethod.DELETE, ADMIN + "/" + id, null));
            } finally {
                jdbc.update("DELETE FROM site_setting WHERE setting_key=?", "music.playlist." + owner.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    @Test
    void importMp4KeepsOnlySoundAndNeverPublishesTheSourceVideo() throws Exception {
        String music = "/api/v1/admin/music";
        byte[] movie = sampleMp4(true);
        byte[] silent = sampleMp4(false);
        try (var owner = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                var invalid = postFile(owner, music + "/upload", "无声.mp4", MediaType.APPLICATION_OCTET_STREAM, silent);
                assertEquals(400, invalid.getStatusCode().value());
                assertTrue(invalid.getBody().path("info").asText().contains("没有音轨"));
                assertEquals(0, ok(action(owner, HttpMethod.GET, ADMIN, null)).path("total").asInt());

                var direct = upload(owner, music + "/upload", "视频.MP4", MediaType.APPLICATION_OCTET_STREAM, movie);
                assertEquals("视频.m4a", direct.path("name").asText());
                assertEquals("audio/mp4", direct.path("mime").asText());
                assertEquals("PRIVATE", direct.path("visibility").asText());
                assertEquals(1, ok(action(owner, HttpMethod.GET, ADMIN, null)).path("total").asInt());
                long track = direct.path("id").asLong();
                assertEquals(404, read(track, null).getStatusCode().value());
                Path sound = Files.write(uploads.resolve("sound.m4a"), read(track, owner).getBody());
                var check = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "stream=codec_type",
                        "-of", "csv=p=0", sound.toString()).start();
                assertTrue(check.waitFor(10, TimeUnit.SECONDS));
                assertEquals(0, check.exitValue());
                assertEquals("audio", new String(check.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip());

                var original = upload(owner, "原片.mp4", MediaType.APPLICATION_OCTET_STREAM, movie);
                assertEquals("video/mp4", original.path("mime").asText());
                long videoId = original.path("id").asLong();
                String extract = music + "/extract/" + videoId;
                assertEquals(404, action(other, HttpMethod.POST, extract, null).getStatusCode().value());
                var audio = ok(action(owner, HttpMethod.POST, extract, null));
                assertEquals("audio/mp4", audio.path("mime").asText());
                long extractedId = audio.path("id").asLong();
                assertNotEquals(videoId, extractedId);
                ok(action(owner, HttpMethod.PUT, music, Map.of("version", 0,
                        "tracks", List.of(Map.of("mediaId", extractedId, "title", "原片")),
                        "visibilityChanges", Map.of(Long.toString(extractedId), "PUBLIC"))));
                assertEquals(MediaType.parseMediaType("audio/mp4"), read(extractedId, null).getHeaders().getContentType());
                assertEquals(404, read(videoId, null).getStatusCode().value());
                assertArrayEquals(movie, read(videoId, owner).getBody());
            } finally {
                jdbc.update("DELETE FROM site_setting WHERE setting_key=?", "music.playlist." + owner.id());
                jdbc.update("DELETE FROM media_asset WHERE owner_id=?", owner.id());
            }
        }
    }

    private byte[] sampleMp4(boolean withSound) throws Exception {
        Path output = uploads.resolve(withSound ? "soundtrack.mp4" : "silent.mp4");
        var args = new ArrayList<>(List.of("ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
                "testsrc2=duration=1:size=96x64:rate=5"));
        if (withSound) args.addAll(List.of("-f", "lavfi", "-i", "sine=frequency=440:duration=1", "-c:a", "aac"));
        args.addAll(List.of("-c:v", "mpeg4", output.toString()));
        var process = new ProcessBuilder(args).inheritIO().start();
        assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue());
        return Files.readAllBytes(output);
    }

    private JsonNode upload(AdminHttpFixture user, String filename, MediaType declaredType, byte[] bytes) {
        return upload(user, ADMIN, filename, declaredType, bytes);
    }

    private JsonNode upload(AdminHttpFixture user, String endpoint, String filename, MediaType declaredType, byte[] bytes) {
        return ok(postFile(user, endpoint, filename, declaredType, bytes));
    }

    private ResponseEntity<JsonNode> postFile(AdminHttpFixture user, String endpoint, String filename,
                                              MediaType declaredType, byte[] bytes) {
        var resource = new ByteArrayResource(bytes) {
            @Override public String getFilename() { return filename; }
        };
        var fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(declaredType);
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("file", new HttpEntity<>(resource, fileHeaders));
        HttpHeaders requestHeaders = user.headers();
        requestHeaders.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.exchange(endpoint, HttpMethod.POST, new HttpEntity<>(body, requestHeaders), JsonNode.class);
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
