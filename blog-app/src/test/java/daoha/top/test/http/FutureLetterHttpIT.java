package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.infrastructure.dao.IAdminUserDao;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 使用真实 MySQL、读者登录和 HTTP。关闭投递调度，不注册邮箱、不触发发信。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "blog.future-letters.enabled=false", "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
class FutureLetterHttpIT {
    private static final String ROOT = "/api/v1/reader/future-letters";
    private static final String MESSAGE = "只有未来的我才会读到这一行。\n愿你还喜欢写代码。";
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired IPasswordHash passwords;
    @Autowired IAdminUserDao admins;
    private final String suffix = UUID.randomUUID() + "@example.test";
    private final String password = UUID.randomUUID().toString();
    private final HttpHeaders guest = AdminHttpFixture.writeHeaders();
    private HttpHeaders author;

    @BeforeEach void start() {
        author = reader("author");
    }

    private HttpHeaders reader(String name) {
        String email = name + suffix;
        db.update("INSERT INTO reader_account(email,nickname,status,password_hash) VALUES(?,?,'ACTIVE',?)",
                email, name, passwords.encode(password));
        var login = http.exchange("/api/v1/reader/session", POST,
                new HttpEntity<>(Map.of("email", email, "password", password), guest), JsonNode.class);
        assertEquals(200, login.getStatusCode().value());
        String cookie = login.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.startsWith("BLOG_READER="));
        var headers = AdminHttpFixture.writeHeaders();
        headers.set(HttpHeaders.COOKIE, cookie.split(";", 2)[0]);
        return headers;
    }

    @AfterEach void cleanup() {
        db.update("""
                DELETE FROM future_letter WHERE reader_id IN
                (SELECT id FROM reader_account WHERE email IN (?,?))
                """, "author" + suffix, "other" + suffix);
        db.update("DELETE FROM reader_account WHERE email IN (?,?)", "author" + suffix, "other" + suffix);
    }

    private JsonNode expect(HttpHeaders headers, HttpMethod method, String path, Object body, int expected) {
        var result = http.exchange(ROOT + path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(expected, result.getStatusCode().value(), () -> String.valueOf(result.getBody()));
        var envelope = result.getBody();
        assertNotNull(envelope);
        if (expected == 200) {
            assertEquals("0000", envelope.path("code").asText());
            assertEquals("no-store", result.getHeaders().getCacheControl());
        } else {
            assertFalse(envelope.toString().contains("只有未来的我"));
        }
        return envelope.path("data");
    }

    private static Map<String, String> letter(String subject, String body, Instant when) {
        return new HashMap<>(Map.of("requestId", UUID.randomUUID().toString(), "subject", subject,
                "body", body, "deliverAt", when.truncatedTo(ChronoUnit.SECONDS).toString()));
    }

    private static Map<String, String> tomorrow() {
        return letter("给明天的自己", MESSAGE, Instant.now().plus(1, ChronoUnit.DAYS));
    }

    private JsonNode submit(HttpHeaders user, Map<String, String> form) {
        var data = expect(user, POST, "", form, 200);
        assertTrue(data.path("id").asLong() > 0);
        assertEquals(form.get("subject"), data.path("subject").asText());
        assertEquals("PENDING", data.path("status").asText());
        assertEquals(Instant.parse(form.get("deliverAt")), Instant.parse(data.path("deliverAt").asText()));
        assertTrue(data.hasNonNull("createdAt"));
        assertFalse(data.hasNonNull("sentAt"));
        assertSealed(data);
        return data;
    }

    private static void assertSealed(JsonNode summary) {
        assertFalse(summary.has("body"));
        assertFalse(summary.has("email"));
        assertFalse(summary.toString().contains("只有未来的我"));
    }

    @Test void expectedReaderPreventsCrossTabInboxAndWriteRaces() {
        long reader = db.queryForObject("SELECT id FROM reader_account WHERE email=?", Long.class, "author" + suffix);
        String expected = "X-Blog-Expected-Author";
        author.set(expected, "READER:" + reader);
        var letter = submit(author, tomorrow());
        String path = "/" + letter.path("id").asLong();
        var other = reader("other");
        other.set(expected, "READER:" + reader);
        expect(other, POST, "", tomorrow(), 409);
        expect(other, GET, "", null, 409);
        expect(other, GET, path, null, 409);
        expect(other, DELETE, path, null, 409);
        other.remove(expected);
        assertEquals(0, expect(other, GET, "", null, 200).path("total").asInt(-1));
        author.set(expected, "OWNER:" + reader);
        expect(author, DELETE, path, null, 409);
        author.set(expected, "READER:" + reader);
        assertEquals(1, expect(author, GET, "", null, 200).path("total").asInt(-1));
        expect(author, DELETE, path, null, 200);
    }

    @Test void readerSessionIsRequiredAndPrivilegesNeverCrossAccounts() {
        var form = tomorrow();
        var saved = submit(author, form);
        String path = "/" + saved.path("id").asLong();
        try (var admin = AdminHttpFixture.create(admins, http)) {
            for (var visitor : new HttpHeaders[]{guest, admin.headers()}) {
                expect(visitor, GET, "", null, 401);
                expect(visitor, POST, "", form, 401);
                expect(visitor, GET, path, null, 401);
                expect(visitor, DELETE, path, null, 401);
            }
        }
        var noMarker = new HttpHeaders();
        noMarker.putAll(author);
        noMarker.remove("X-Blog-Request");
        expect(noMarker, POST, "", tomorrow(), 403);
        expect(noMarker, DELETE, path, null, 403);
        var other = reader("other");
        assertEquals(0, expect(other, GET, "", null, 200).path("total").asInt(-1));
        expect(other, GET, path, null, 404);
        expect(other, DELETE, path, null, 404);
        // 幂等键只在同一读者的范围内有效。
        assertNotEquals(saved.path("id"), submit(other, form).path("id"));
        var own = expect(author, GET, "", null, 200);
        assertEquals(1, own.path("total").asInt());
        assertEquals(saved.path("id"), own.at("/items/0/id"));
        expect(author, GET, path, null, 409);
        db.update("UPDATE reader_account SET status='DISABLED' WHERE email=?", "author" + suffix);
        expect(author, GET, "", null, 401);
    }

    @Test void retriesMatchTheFullContentAndCancellationCannotBeReplayed() {
        var form = tomorrow();
        var saved = submit(author, form);
        long id = saved.path("id").asLong();
        assertEquals(saved, submit(author, form));
        for (var mutation : Map.of("subject", "另一个主题", "body", "另一封信",
                "deliverAt", Instant.parse(form.get("deliverAt")).plusSeconds(90).toString()).entrySet()) {
            var changed = new HashMap<>(form);
            changed.put(mutation.getKey(), mutation.getValue());
            expect(author, POST, "", changed, 409);
        }
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM future_letter f JOIN reader_account r ON f.reader_id=r.id
                WHERE r.email=? AND f.request_id=? AND f.body=? AND f.status='PENDING'
                """, Integer.class, "author" + suffix, form.get("requestId"), MESSAGE));
        expect(author, DELETE, "/" + id, null, 200);
        assertEquals("CANCELLED", db.queryForObject("SELECT status FROM future_letter WHERE id=?", String.class, id));
        expect(author, POST, "", form, 409);
        assertEquals(0, expect(author, GET, "", null, 200).path("total").asInt(-1));
        expect(author, GET, "/" + id, null, 404);
    }

    @Test void simultaneousSubmissionsShareOneEnvelope() throws Exception {
        var form = tomorrow();
        var start = new CompletableFuture<Void>();
        var first = start.thenApplyAsync(ignored -> submit(author, form));
        var second = start.thenApplyAsync(ignored -> submit(author, form));
        start.complete(null);
        CompletableFuture.allOf(first, second).get(30, TimeUnit.SECONDS);
        assertEquals(first.join().path("id"), second.join().path("id"));
        assertEquals(1, expect(author, GET, "", null, 200).path("total").asInt());
    }

    @Test void onlyTheRecipientCanOpenAfterDeliveryAndListsStaySealed() {
        var other = reader("other");
        long id = submit(author, tomorrow()).path("id").asLong();
        String path = "/" + id;
        expect(author, GET, path, null, 409);
        assertSealed(expect(author, GET, "", null, 200).at("/items/0"));
        // 同一条 SQL 写入已送达状态和过去时间，避免产生任何可被实际投递任务领取的到期记录。
        assertEquals(1, db.update("""
                UPDATE future_letter SET created_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY,
                    deliver_at=UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE, status='SENT', sent_at=UTC_TIMESTAMP(6), available_at=NULL
                WHERE id=? AND status='PENDING'
                """, id));
        expect(other, GET, path, null, 404);
        expect(other, DELETE, path, null, 404);
        expect(author, DELETE, path, null, 409);
        var summary = expect(author, GET, "", null, 200).at("/items/0");
        assertSealed(summary);
        assertEquals("SENT", summary.path("status").asText());
        assertTrue(summary.hasNonNull("sentAt"));
        var detail = expect(author, GET, path, null, 200);
        assertEquals(MESSAGE, detail.path("body").asText());
        assertEquals(id, detail.path("id").asLong());
    }

    @Test void validatesTimeAndTextBoundariesAndPaginatesWithoutRevealingTheBody() {
        var now = Instant.now();
        for (var invalid : Map.of("subject", "字".repeat(81), "body", "信".repeat(5001),
                "requestId", "invalid", "deliverAt", "not-a-date").entrySet()) {
            var form = tomorrow();
            form.put(invalid.getKey(), invalid.getValue());
            expect(author, POST, "", form, 400);
        }
        for (String key : Set.of("requestId", "subject", "body", "deliverAt")) {
            var form = tomorrow();
            form.remove(key);
            expect(author, POST, "", form, 400);
        }
        var tomorrow = now.plus(1, ChronoUnit.DAYS);
        expect(author, POST, "", letter("  ", MESSAGE, tomorrow), 400);
        expect(author, POST, "", letter("主题", " \n ", tomorrow), 400);
        for (var when : new Instant[]{now.minusSeconds(1), now.plusSeconds(59), now.plus(3661, ChronoUnit.DAYS)})
            expect(author, POST, "", letter("越界", MESSAGE, when), 400);
        assertEquals(0, expect(author, GET, "", null, 200).path("total").asInt(-1));
        long shortId = submit(author, letter("寄", "收", now.plusSeconds(180))).path("id").asLong();
        long longId = submit(author, letter("字".repeat(80), "信".repeat(5000), now.plus(3649, ChronoUnit.DAYS)))
                .path("id").asLong();
        var first = expect(author, GET, "?page=1&pageSize=1", null, 200);
        var second = expect(author, GET, "?page=2&pageSize=1", null, 200);
        for (var page : new JsonNode[]{first, second}) {
            assertEquals(2, page.path("total").asInt());
            assertEquals(1, page.path("items").size());
            assertSealed(page.at("/items/0"));
        }
        assertEquals(Set.of(shortId, longId),
                Set.of(first.at("/items/0/id").asLong(), second.at("/items/0/id").asLong()));
        assertEquals(0, expect(author, GET, "?page=3&pageSize=1", null, 200).path("items").size());
        expect(author, GET, "?page=0&pageSize=10", null, 400);
        expect(author, GET, "?page=1&pageSize=0", null, 400);
    }
}
