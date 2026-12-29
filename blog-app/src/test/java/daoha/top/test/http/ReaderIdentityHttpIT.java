package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.letter.adapter.repository.IFutureLetterRepository;
import daoha.top.domain.letter.service.FutureLetterDelivery;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 用独立 SMTP 收件箱、MySQL、HTTP 和两种真实 Cookie 验证注册与凭据生命周期。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "blog.future-letters.enabled=false")
@EnabledIfEnvironmentVariable(named = "BLOG_TEST_INBOX_PYTHON", matches = ".+")
class ReaderIdentityHttpIT {
    private static final String ROOT = "/api/v1/reader";
    private static final LocalSmtpInbox MAIL = new LocalSmtpInbox();
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate db;
    @Autowired private IAdminUserDao admins;
    @Autowired private FutureLetterDelivery delivery;
    @Autowired private IFutureLetterRepository letters;

    @DynamicPropertySource
    static void mailSettings(DynamicPropertyRegistry properties) throws Exception {
        MAIL.configure(properties);
    }

    @AfterAll
    static void closeMailbox() throws Exception {
        MAIL.close();
    }

    @Test
    void registrationResetAndIndependentSessions() throws Exception {
        String email = "reader-it-" + UUID.randomUUID() + "@example.test";
        String firstPassword = UUID.randomUUID().toString();
        String nextPassword = UUID.randomUUID().toString();
        try (AdminHttpFixture admin = AdminHttpFixture.create(admins, http)) {
            HttpHeaders both = admin.headers();
            String adminCookie = both.getFirst(HttpHeaders.COOKIE);
            var address = Map.of("email", email);
            send("/registration", address, both, HttpStatus.OK);
            assertEquals("PENDING", state(email));
            String lookup = "/api/v1/admin/readers?email=" + email.toUpperCase(java.util.Locale.ROOT);
            long readerId = db.queryForObject("SELECT id FROM reader_account WHERE email=?", Long.class, email);
            String change = "/api/v1/admin/readers/" + readerId + "/status";
            expect(lookup, HttpMethod.GET, null, both, HttpStatus.NOT_FOUND);
            expect(change, HttpMethod.PUT, Map.of("status", "ACTIVE"), both, HttpStatus.NOT_FOUND);
            String verification = MAIL.codeFor(email, "验证注册邮箱");
            String stored = db.queryForObject("SELECT code_hash FROM reader_challenge WHERE reader_id=? AND purpose='VERIFY'", String.class, readerId);
            assertNotNull(stored);
            assertTrue(stored.startsWith("$2"));
            for (String invalid : new String[]{"12345", "1234567", "123abc", "a".repeat(22)}) {
                send("/verification", Map.of("email", email, "code", invalid, "nickname", "读者", "password", firstPassword),
                        both, HttpStatus.BAD_REQUEST);
            }
            var register = Map.of("email", email, "code", verification, "nickname", "真实读者", "password", firstPassword);
            send("/verification", register, both, HttpStatus.OK);
            assertEquals("ACTIVE", state(email));
            send("/verification", register, both, HttpStatus.BAD_REQUEST);
            String cookie1 = login(email, firstPassword, both);
            both.set(HttpHeaders.COOKIE, adminCookie + "; " + cookie1);
            assertEquals(email, expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.OK).getBody()
                    .path("data").path("email").asText());
            expect("/api/v1/admin/session", HttpMethod.GET, null, both, HttpStatus.OK);

            both.set("X-Blog-Expected-Author", "READER:" + (readerId + 1));
            var staleLogout = expect(ROOT + "/session", HttpMethod.DELETE, null, both, HttpStatus.CONFLICT);
            assertNull(staleLogout.getHeaders().getFirst(HttpHeaders.SET_COOKIE));
            assertEquals(readerId, expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.OK)
                    .getBody().at("/data/id").asLong());
            both.set("X-Blog-Expected-Author", "READER:" + readerId);
            expect(ROOT + "/session", HttpMethod.DELETE, null, both, HttpStatus.OK);
            both.remove("X-Blog-Expected-Author");
            expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.UNAUTHORIZED);
            expect("/api/v1/admin/session", HttpMethod.GET, null, both, HttpStatus.OK);
            String cookie2 = login(email, firstPassword, both);
            both.set(HttpHeaders.COOKIE, adminCookie + "; " + cookie2);

            send("/password/forgot", address, both, HttpStatus.OK);
            String resetCode = MAIL.codeFor(email, "重置读者密码");
            var reset = Map.of("email", email, "code", resetCode, "password", nextPassword);
            send("/password/reset", Map.of("email", email, "code", verification, "password", nextPassword), both, HttpStatus.BAD_REQUEST);
            send("/password/reset", reset, both, HttpStatus.OK);
            send("/password/reset", reset, both, HttpStatus.BAD_REQUEST);
            expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.UNAUTHORIZED);
            send("/session", Map.of("email", email, "password", firstPassword), both, HttpStatus.UNAUTHORIZED);
            String cookie3 = login(email, nextPassword, both);
            both.set(HttpHeaders.COOKIE, adminCookie + "; " + cookie3);
            JsonNode found = expect(lookup, HttpMethod.GET, null, both, HttpStatus.OK).getBody().path("data");
            assertEquals(4, found.size());
            assertEquals(readerId, found.path("id").asLong());
            assertEquals(email, found.path("email").asText());
            assertEquals("真实读者", found.path("nickname").asText());
            assertEquals("ACTIVE", found.path("status").asText());
            HttpHeaders readerOnly = AdminHttpFixture.writeHeaders();
            readerOnly.set(HttpHeaders.COOKIE, cookie3);
            expect(lookup, HttpMethod.GET, null, readerOnly, HttpStatus.UNAUTHORIZED);
            expect(change, HttpMethod.PUT, Map.of("status", "DISABLED"), readerOnly, HttpStatus.UNAUTHORIZED);
            expect(change, HttpMethod.PUT, Map.of("status", "PENDING"), both, HttpStatus.BAD_REQUEST);
            assertEquals("DISABLED", expect(change, HttpMethod.PUT, Map.of("status", "DISABLED"), both,
                    HttpStatus.OK).getBody().path("data").path("status").asText());
            assertEquals("DISABLED", state(email));
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM reader_session WHERE reader_id=?", Integer.class, readerId));
            expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.UNAUTHORIZED);
            send("/session", Map.of("email", email, "password", nextPassword), both, HttpStatus.UNAUTHORIZED);
            expect(change, HttpMethod.PUT, Map.of("status", "ACTIVE"), both, HttpStatus.OK);
            assertEquals("ACTIVE", state(email));
            expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.UNAUTHORIZED);
            String cookie4 = login(email, nextPassword, both);
            both.set(HttpHeaders.COOKIE, adminCookie + "; " + cookie4);
            expect("/api/v1/admin/session", HttpMethod.DELETE, null, both, HttpStatus.OK);
            expect(ROOT + "/session", HttpMethod.GET, null, both, HttpStatus.OK);
        } finally {
            cleanup(email);
        }
    }

    @Test
    void expiredChallengeAndRejectedOrigins() throws Exception {
        String email = "reader-it-" + UUID.randomUUID() + "@example.test";
        var address = Map.of("email", email);
        HttpHeaders headers = AdminHttpFixture.writeHeaders();
        try {
            headers.setOrigin("https://untrusted.example");
            send("/registration", address, headers, HttpStatus.FORBIDDEN);
            headers.remove(HttpHeaders.ORIGIN);
            headers.remove("X-Blog-Request");
            send("/registration", address, headers, HttpStatus.FORBIDDEN);
            headers = AdminHttpFixture.writeHeaders();
            send("/registration", address, headers, HttpStatus.OK);
            String code = MAIL.codeFor(email, "验证注册邮箱");
            db.update("UPDATE reader_challenge SET expires_at=UTC_TIMESTAMP(6) - INTERVAL 1 SECOND "
                    + "WHERE reader_id=(SELECT id FROM reader_account WHERE email=?)", email);
            send("/verification", Map.of("email", email, "code", code, "password", UUID.randomUUID().toString(),
                    "nickname", "过期测试"), headers, HttpStatus.BAD_REQUEST);
            assertEquals("PENDING", state(email));
            send("/registration", address, headers, HttpStatus.OK);
            String latest = MAIL.codeFor(email, "验证注册邮箱", code);
            send("/verification", Map.of("email", email, "code", code, "password", UUID.randomUUID().toString(),
                    "nickname", "重发测试"), headers, HttpStatus.BAD_REQUEST);
            send("/verification", Map.of("email", email, "code", latest, "password", UUID.randomUUID().toString(),
                    "nickname", "重发测试"), headers, HttpStatus.OK);
            assertEquals("ACTIVE", state(email));
        } finally {
            cleanup(email);
        }
    }

    private String state(String email) {
        return db.queryForObject("SELECT status FROM reader_account WHERE email=?", String.class, email);
    }

    @Test
    void invalidMailboxesAndPerAddressQuota() {
        HttpHeaders headers = AdminHttpFixture.writeHeaders();
        for (String email : new String[]{".alice@example.test", "alice.@example.test",
                "alice@-example.test", "alice@example-.test", "alice@" + "x".repeat(64) + ".test",
                "a".repeat(65) + "@example.test"}) {
            send("/registration", Map.of("email", email), headers, HttpStatus.BAD_REQUEST);
        }
        // 未注册邮箱的找回请求也必须消耗配额；不同大小写进入同一限流窗口。
        String email = "no-account-" + UUID.randomUUID() + "@example.test";
        for (int i = 0; i < 3; i++) send("/password/forgot", Map.of("email", email), headers, HttpStatus.OK);
        var limited = send("/password/forgot", Map.of("email", email.toUpperCase(java.util.Locale.ROOT)),
                headers, HttpStatus.TOO_MANY_REQUESTS);
        assertEquals("0429", limited.getBody().path("code").asText());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void futureMailRecoversExpiredClaimAndDeliversToActiveOwnerOnly() throws Exception {
        // 未提交的到期记录只对当前测试可见，结束后整体回滚。邮件由回环 SMTP 真实接收。
        assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM future_letter WHERE available_at<=UTC_TIMESTAMP(6)", Long.class));
        String email = "letter-" + UUID.randomUUID() + "@example.test";
        db.update("INSERT INTO reader_account(email,nickname,status) VALUES(?,'收信人','ACTIVE')", email);
        long reader = db.queryForObject("SELECT id FROM reader_account WHERE email=?", Long.class, email);
        db.update("""
                INSERT INTO future_letter(reader_id, request_id, subject, body, deliver_at, available_at)
                VALUES(?,?,'给以后的我','还记得第一次写信吗？',UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6))
                """, reader, UUID.randomUUID().toString());
        var old = letters.claimNext().orElseThrow();
        assertTrue(letters.claimNext().isEmpty());
        db.update("UPDATE future_letter SET available_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?", old.id());
        assertTrue(delivery.deliverNext());
        assertFalse(letters.finish(old, false, 60));
        assertEquals("SENT", db.queryForObject("SELECT status FROM future_letter WHERE id=?", String.class, old.id()));
        assertFalse(delivery.deliverNext());
        db.update("UPDATE reader_account SET status='DISABLED' WHERE id=?", reader);
        db.update("""
                INSERT INTO future_letter(reader_id, request_id, subject, body, deliver_at, available_at)
                VALUES(?,?,'停用期间','不可寄出',UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6))
                """, reader, UUID.randomUUID().toString());
        assertTrue(delivery.deliverNext());
        assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM future_letter WHERE reader_id=? AND status='FAILED'",
                Long.class, reader));
        var received = MAIL.messages(email);
        assertEquals(1, received.size());
        var mail = received.get(0);
        assertEquals(1, mail.getAllRecipients().length);
        assertTrue(mail.getSubject().contains("给以后的我"));
        assertTrue(mail.isMimeType("text/plain"));
        assertTrue(((String) mail.getContent()).contains("还记得第一次写信吗？"));
    }

    private void cleanup(String email) {
        db.update("DELETE FROM reader_session WHERE reader_id=(SELECT id FROM reader_account WHERE email=?)", email);
        db.update("DELETE FROM reader_challenge WHERE reader_id=(SELECT id FROM reader_account WHERE email=?)", email);
        db.update("DELETE FROM reader_account WHERE email=?", email);
    }

    private String login(String email, String password, HttpHeaders headers) {
        var result = send("/session", Map.of("email", email, "password", password), headers, HttpStatus.OK);
        String cookie = result.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.startsWith("BLOG_READER=") && cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"));
        return cookie.split(";", 2)[0];
    }

    private ResponseEntity<JsonNode> send(String path, Object body, HttpHeaders headers, HttpStatus status) {
        return expect(ROOT + path, HttpMethod.POST, body, headers, status);
    }

    private ResponseEntity<JsonNode> expect(String path, HttpMethod method, Object body, HttpHeaders headers, HttpStatus status) {
        var result = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(status, result.getStatusCode(), () -> method + " " + path + " " + result.getBody());
        return result;
    }
}
