package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.media.service.MediaLibraryService;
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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 使用真实站主、匿名访客和后台定时任务，核对预约、发布以及媒体可见性。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ArticleScheduleHttpIT {
    private static final String ADMIN = "/api/v1/admin/articles";
    private static final String PUBLIC = "/api/v1/articles/";
    private final String slug = "schedule-" + UUID.randomUUID();
    private AdminHttpFixture author;
    private Long cover;

    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;
    @Autowired MediaLibraryService media;

    @BeforeEach void login() {
        author = AdminHttpFixture.create(admins, http);
    }

    @AfterEach void cleanup() {
        if (author == null) return;
        try (var account = author) {
            db.update("DELETE FROM article WHERE owner_id=?", account.id());
            if (cover != null) media.delete(account.id(), cover);
            db.update("DELETE FROM studio_activity WHERE owner_id=?", account.id());
        }
    }

    private JsonNode request(HttpMethod method, String path, Object input, int expected) {
        var response = http.exchange(path, method, new HttpEntity<>(input, author.headers()), JsonNode.class);
        assertEquals(expected, response.getStatusCode().value(), () -> path + " " + response.getBody());
        if (expected == 200) assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private Map<String, Object> article() {
        return new HashMap<>(Map.of("slug", slug, "title", "给明天的信", "articleType", "DIARY",
                "bodyMarkdown", "等到约定的时间再拆开。", "visibility", "PUBLIC", "publicMedia", List.of()));
    }

    private Instant later(long seconds) {
        var now = db.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        return now.toInstant(ZoneOffset.UTC).plusSeconds(seconds).truncatedTo(ChronoUnit.MILLIS);
    }

    private String path(JsonNode item) {
        return ADMIN + "/" + item.required("id").asLong();
    }

    private int version(JsonNode item) {
        return item.required("version").asInt();
    }

    private JsonNode transition(JsonNode item, String action) {
        return request(POST, path(item) + "/" + action, Map.of("version", version(item)), 200);
    }

    private void assertScheduled(JsonNode item, String status, Instant due) {
        assertEquals(status, item.path("status").asText());
        assertEquals(due, Instant.parse(item.path("scheduledAt").asText()));
        assertFalse(item.required("scheduleFailed").asBoolean());
    }

    private void assertUnscheduled(JsonNode item, String status) {
        assertEquals(status, item.path("status").asText());
        assertNull(item.path("scheduledAt").asText(null));
        assertFalse(item.required("scheduleFailed").asBoolean());
    }

    private void assertHidden(String articleSlug) {
        assertEquals(404, http.getForEntity(PUBLIC + articleSlug, JsonNode.class).getStatusCode().value());
    }

    private void uploadCover() throws Exception {
        var png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", png);
        cover = media.upload(author.id(), "邮筒.png", new ByteArrayInputStream(png.toByteArray())).id();
    }

    private void awaitWorker(int expected) throws InterruptedException {
        // 轮询真实提交结果，允许调度器在预约时间之后的下一轮才处理。
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? AND (status='PUBLISHED' OR schedule_failed)",
                Integer.class, author.id()) < expected) {
            assertTrue(System.nanoTime() < deadline, () -> "预约未执行 " + db.queryForList(
                    "SELECT status, scheduled_at, schedule_failed FROM article WHERE owner_id=?", author.id()));
            Thread.sleep(150);
        }
    }

    @Test void onlyDueArticlesAndTheirApprovedPublicMediaBecomeVisible() throws Exception {
        uploadCover();
        String imagePath = "/media/" + cover;
        var input = article();
        input.put("coverMediaId", cover);
        input.put("publicationTime", later(3600).toString());
        request(POST, ADMIN + "/schedule", input, 400);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));

        // 同一轮等待覆盖公开和私密文章，保留毫秒并使用非 UTC 偏移。
        var due = later(5);
        input.put("publicationTime", due.atOffset(ZoneOffset.ofHours(8)).toString());
        input.put("publicMedia", List.of(cover));
        var scheduled = request(POST, ADMIN + "/schedule", input, 200);
        assertScheduled(scheduled, "DRAFT", due);
        assertNull(scheduled.path("publishedAt").asText(null));
        assertHidden(slug);
        assertEquals(404, http.getForEntity(imagePath, byte[].class).getStatusCode().value());
        var secret = article();
        secret.put("slug", slug + "-private");
        secret.put("visibility", "PRIVATE");
        secret.put("publicationTime", due.toString());
        var privateDraft = request(POST, ADMIN + "/schedule", secret, 200);
        assertScheduled(privateDraft, "DRAFT", due);

        awaitWorker(2);
        for (var draft : List.of(scheduled, privateDraft)) {
            var live = request(GET, path(draft), null, 200);
            assertUnscheduled(live, "PUBLISHED");
            assertEquals(draft.required("visibility"), live.required("visibility"));
            assertEquals(due, Instant.parse(live.path("publishedAt").asText()));
            assertEquals(LocalDateTime.ofInstant(due, ZoneOffset.UTC), db.queryForObject(
                    "SELECT published_at FROM article WHERE id=?", LocalDateTime.class, draft.path("id").asLong()));
        }
        var publicPage = http.getForEntity(PUBLIC + slug, JsonNode.class);
        assertEquals(200, publicPage.getStatusCode().value());
        assertEquals(due, Instant.parse(publicPage.getBody().at("/data/publishedAt").asText()));
        assertEquals(200, http.getForEntity(imagePath, byte[].class).getStatusCode().value());
        assertHidden(slug + "-private");
    }

    @Test void newlyPrivateCoverStopsPublicationUntilAuthorApprovesAgain() throws Exception {
        uploadCover();
        media.visibility(author.id(), cover, "PUBLIC");
        var input = article();
        input.put("coverMediaId", cover);
        input.put("publicationTime", later(4).toString());
        var scheduled = request(POST, ADMIN + "/schedule", input, 200);
        media.visibility(author.id(), cover, "PRIVATE");
        awaitWorker(1);
        var failed = request(GET, path(scheduled), null, 200);
        assertTrue(failed.required("scheduleFailed").asBoolean());
        assertEquals("DRAFT", failed.path("status").asText());
        assertNull(failed.path("publishedAt").asText(null));
        assertHidden(slug);
        assertEquals(404, http.getForEntity("/media/" + cover, byte[].class).getStatusCode().value());

        var retry = later(3600);
        input.put("version", version(failed));
        input.put("publicationTime", retry.toString());
        request(POST, path(failed) + "/schedule", input, 400);
        input.put("publicMedia", List.of(cover));
        assertScheduled(request(POST, path(failed) + "/schedule", input, 200), "DRAFT", retry);
        assertEquals(404, http.getForEntity("/media/" + cover, byte[].class).getStatusCode().value());
    }

    @Test void revokingApprovedCoverImmediatelyInvalidatesFutureScheduleAndItsVersion() throws Exception {
        uploadCover();
        var input = article();
        input.put("coverMediaId", cover);
        input.put("publicMedia", List.of(cover));
        var due = later(86400);
        input.put("publicationTime", due.toString());
        var planned = request(POST, ADMIN + "/schedule", input, 200);
        String path = path(planned);
        assertScheduled(planned, "DRAFT", due);
        media.visibility(author.id(), cover, "PUBLIC");
        var beforeRevocation = request(GET, path, null, 200);
        assertScheduled(beforeRevocation, "DRAFT", due);
        media.visibility(author.id(), cover, "PRIVATE");
        var failed = request(GET, path, null, 200);
        assertTrue(failed.required("scheduleFailed").asBoolean());
        assertTrue(version(failed) > version(beforeRevocation));
        assertEquals("DRAFT", failed.path("status").asText());
        assertNull(failed.path("publishedAt").asText(null));
        assertHidden(slug);
        assertEquals(404, http.getForEntity("/media/" + cover, byte[].class).getStatusCode().value());

        input.put("version", version(beforeRevocation));
        request(POST, path + "/schedule", input, 409);
        input.put("version", version(failed));
        input.put("publicMedia", List.of());
        request(POST, path + "/schedule", input, 400);
        assertTrue(request(GET, path, null, 200).required("scheduleFailed").asBoolean());
        input.put("publicMedia", List.of(cover));
        assertScheduled(request(POST, path + "/schedule", input, 200), "DRAFT", due);
        assertEquals(404, http.getForEntity("/media/" + cover, byte[].class).getStatusCode().value());
    }

    @Test void reschedulingRejectsStaleVersionsOtherOwnersAndOrdinaryWritesUntilCancelled() {
        var input = article();
        var draft = request(POST, ADMIN, input, 200);
        String path = path(draft);
        input.put("version", version(draft));
        input.put("publicationTime", later(3600).toString());
        var first = request(POST, path + "/schedule", input, 200);
        var due = later(7200);
        input.put("publicationTime", due.toString());
        input.put("title", "改期后的信");
        request(POST, path + "/schedule", input, 409);
        input.put("version", version(first));
        var changed = request(POST, path + "/schedule", input, 200);
        assertScheduled(changed, "DRAFT", due);
        assertEquals("改期后的信", changed.path("title").asText());
        request(POST, path + "/cancel-schedule", Map.of("version", version(first)), 409);

        int current = version(changed);
        input.put("version", current);
        input.put("publicationTime", later(10800).toString());
        try (var other = AdminHttpFixture.create(admins, http)) {
            var schedule = http.exchange(path + "/schedule", POST,
                    new HttpEntity<>(input, other.headers()), JsonNode.class);
            assertEquals(404, schedule.getStatusCode().value());
            var cancel = http.exchange(path + "/cancel-schedule", POST,
                    new HttpEntity<>(Map.of("version", current), other.headers()), JsonNode.class);
            assertEquals(404, cancel.getStatusCode().value());
        }
        input.remove("publicationTime");
        input.put("title", "不应写入");
        request(PUT, path, input, 409);
        request(PUT, path + "/autosave", input, 409);
        request(POST, path + "/publish", Map.of("version", current), 409);
        assertEquals(changed, request(GET, path, null, 200));
        assertHidden(slug);
        var cancelled = transition(changed, "cancel-schedule");
        assertUnscheduled(cancelled, "DRAFT");
        assertHidden(slug);
        assertUnscheduled(transition(cancelled, "publish"), "PUBLISHED");
        assertEquals(200, http.getForEntity(PUBLIC + slug, JsonNode.class).getStatusCode().value());
    }

    @Test void schedulingPublishedContentTakesItOfflineAndRestoreDoesNotRearmIt() {
        var input = article();
        var live = transition(request(POST, ADMIN, input, 200), "publish");
        assertEquals(200, http.getForEntity(PUBLIC + slug, JsonNode.class).getStatusCode().value());
        var due = later(3600);
        input.put("version", version(live));
        input.put("publicationTime", due.toString());
        var scheduled = request(POST, path(live) + "/schedule", input, 200);
        assertScheduled(scheduled, "OFFLINE", due);
        assertHidden(slug);
        var offline = transition(scheduled, "cancel-schedule");
        assertUnscheduled(offline, "OFFLINE");
        assertHidden(slug);
        input.put("version", version(offline));
        var again = request(POST, path(offline) + "/schedule", input, 200);
        assertScheduled(again, "OFFLINE", due);
        var trashed = transition(again, "trash");
        assertUnscheduled(trashed, "OFFLINE");
        var restored = transition(trashed, "restore");
        assertUnscheduled(restored, "OFFLINE");
        assertUnscheduled(request(GET, path(restored), null, 200), "OFFLINE");
        assertHidden(slug);
    }

    @Test void scheduleRequiresAnUnambiguousFutureTimeAndDoesNotLeavePartialDrafts() {
        var input = article();
        request(POST, ADMIN + "/schedule", input, 400);
        for (var time : List.of("", later(-3600).toString(), later(3600).atOffset(ZoneOffset.UTC).toLocalDateTime().toString())) {
            input.put("publicationTime", time);
            request(POST, ADMIN + "/schedule", input, 400);
        }
        input.put("publicationTime", later(3600).toString());
        request(POST, ADMIN, input, 400);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=?", Integer.class, author.id()));
    }
}
