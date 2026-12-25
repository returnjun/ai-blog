package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.letter.adapter.repository.IFutureLetterRepository;
import daoha.top.domain.letter.service.FutureLetterDelivery;
import daoha.top.infrastructure.dao.IAdminUserDao;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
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

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** 用独立 SMTP 收件箱、MySQL、HTTP 和两种真实 Cookie 验证注册与凭据生命周期。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "blog.future-letters.enabled=false")
@EnabledIfEnvironmentVariable(named = "BLOG_TEST_INBOX_PYTHON", matches = ".+")
class ReaderIdentityHttpIT {
    private static final String ROOT = "/api/v1/reader";
    private static final Pattern CODE = Pattern.compile("(?m)^([0-9]{6})\\s*$");
    private static Path inbox;
    private static Process smtp;
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate db;
    @Autowired private IAdminUserDao admins;
    @Autowired private FutureLetterDelivery delivery;
    @Autowired private IFutureLetterRepository letters;

    @DynamicPropertySource
    static synchronized void mailSettings(DynamicPropertyRegistry properties) throws Exception {
        if (smtp == null) {
            inbox = Files.createTempDirectory("blog-it-mail-");
            Path script = Path.of(ReaderIdentityHttpIT.class.getResource("/mail/local_inbox.py").toURI());
            smtp = new ProcessBuilder(System.getenv("BLOG_TEST_INBOX_PYTHON"), script.toString(), inbox.toString())
                    .redirectErrorStream(true).start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while ((!Files.exists(inbox.resolve("port")) || Files.size(inbox.resolve("port")) == 0)
                    && smtp.isAlive() && System.nanoTime() < deadline) Thread.sleep(40);
            assertTrue(smtp.isAlive() && Files.exists(inbox.resolve("port")), "回环 SMTP 启动失败，需要 Python 3.8–3.11");
        }
        String port = Files.readString(inbox.resolve("port")).strip();
        properties.add("spring.mail.host", () -> "127.0.0.1");
        properties.add("spring.mail.port", () -> port);
        properties.add("spring.mail.properties[mail.smtp.auth]", () -> "false");
        properties.add("spring.mail.properties[mail.smtp.starttls.enable]", () -> "false");
        properties.add("spring.mail.properties[mail.smtp.ssl.enable]", () -> "false");
        properties.add("personal-site.reader.mail-from", () -> "blog@example.test");
    }

    @AfterAll
    static void closeMailbox() throws Exception {
        if (smtp != null) {
            smtp.destroyForcibly();
            assertTrue(smtp.waitFor(5, TimeUnit.SECONDS));
        }
        if (inbox != null) {
            try (var paths = Files.walk(inbox)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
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
            String verification = codeFor(email, "验证注册邮箱");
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
            String resetCode = codeFor(email, "重置读者密码");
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
            String code = codeFor(email, "验证注册邮箱");
            db.update("UPDATE reader_challenge SET expires_at=UTC_TIMESTAMP(6) - INTERVAL 1 SECOND "
                    + "WHERE reader_id=(SELECT id FROM reader_account WHERE email=?)", email);
            send("/verification", Map.of("email", email, "code", code, "password", UUID.randomUUID().toString(),
                    "nickname", "过期测试"), headers, HttpStatus.BAD_REQUEST);
            assertEquals("PENDING", state(email));
            send("/registration", address, headers, HttpStatus.OK);
            String latest = codeFor(email, "验证注册邮箱", code);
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
        int received = 0;
        try (var files = Files.list(inbox.resolve("maildir/new"))) {
            for (Path path : files.toList()) {
                try (InputStream input = Files.newInputStream(path)) {
                    var mail = new MimeMessage(Session.getInstance(new Properties()), input);
                    if (!email.equals(mail.getHeader("To", ""))) continue;
                    assertEquals(1, mail.getAllRecipients().length);
                    assertTrue(mail.getSubject().contains("给以后的我"));
                    assertTrue(mail.isMimeType("text/plain"));
                    assertTrue(((String) mail.getContent()).contains("还记得第一次写信吗？"));
                    received++;
                }
            }
        }
        assertEquals(1, received);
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

    private String codeFor(String email, String subject) throws Exception {
        return codeFor(email, subject, null);
    }

    private String codeFor(String email, String subject, String olderCode) throws Exception {
        try (var files = Files.list(inbox.resolve("maildir/new"))) {
            for (Path path : files.toList()) {
                try (InputStream input = Files.newInputStream(path)) {
                    MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()), input);
                    if (!email.equals(mail.getHeader("To", "")) || !mail.getSubject().contains(subject)) continue;
                    assertTrue(mail.getSubject().contains("春日部邮局"));
                    var matcher = CODE.matcher((String) mail.getContent());
                    assertTrue(matcher.find(), "实际收到的 MIME 邮件缺少验证码");
                    String received = matcher.group(1);
                    if (!received.equals(olderCode)) return received;
                }
            }
        }
        throw new AssertionError("没有找到寄给本测试读者的邮件");
    }
}
