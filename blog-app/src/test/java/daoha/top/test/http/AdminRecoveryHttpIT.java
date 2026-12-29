package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static daoha.top.test.http.AdminHttpFixture.writeHeaders;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;
import static org.springframework.http.HttpStatus.*;

/** 使用临时站主、真实数据库和本机 SMTP 验证绑定、换绑与未登录找回密码。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "blog.future-letters.enabled=false")
@EnabledIfEnvironmentVariable(named = "BLOG_TEST_INBOX_PYTHON", matches = ".+")
class AdminRecoveryHttpIT {
    private static final LocalSmtpInbox MAIL = new LocalSmtpInbox();
    private static final String SESSION = "/api/v1/admin/session";
    private static final String BIND = "/api/v1/admin/recovery-email";
    private static final String RESET = "/api/v1/admin/password-recovery";
    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private JdbcTemplate db;
    @Autowired private IPasswordHash passwords;
    private final String original = UUID.randomUUID().toString();
    private final String next = UUID.randomUUID().toString();
    private final String email = UUID.randomUUID() + "@example.test";

    @DynamicPropertySource
    static void mailSettings(DynamicPropertyRegistry properties) throws Exception {
        MAIL.configure(properties);
    }

    @AfterAll
    static void closeMailbox() throws Exception {
        MAIL.close();
    }

    @Test
    void onlyAuthenticatedOwnerWithCurrentPasswordCanStartBinding() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            var address = Map.of("email", email, "currentPassword", original);
            var missingMarker = writeHeaders();
            missingMarker.remove("X-Blog-Request");
            expect(POST, RESET + "/code", missingMarker, Map.of(), FORBIDDEN);
            var foreignOrigin = writeHeaders();
            foreignOrigin.setOrigin("https://other.example");
            expect(POST, RESET, foreignOrigin, Map.of(), FORBIDDEN);
            expect(GET, BIND, writeHeaders(), null, UNAUTHORIZED);
            expect(POST, BIND + "/code", writeHeaders(), address, UNAUTHORIZED);
            expect(PUT, BIND, writeHeaders(), Map.of(), UNAUTHORIZED);
            assertFalse(info(owner).path("bound").asBoolean(true));
            expect(POST, BIND + "/code", owner.headers(), Map.of("email", email, "currentPassword", next), BAD_REQUEST);
            requestReset(owner, email);
            assertTrue(MAIL.messages(email).isEmpty());
            assertNoChallenges(owner);

            expect(POST, BIND + "/code", owner.headers(), address, OK);
            expect(POST, BIND + "/code", owner.headers(), address, TOO_MANY_REQUESTS);
            assertEquals(1, MAIL.messages(email).size());
            String code = MAIL.codeFor(email, "绑定写作台找回邮箱");
            assertFalse(info(owner).path("bound").asBoolean(true));
            assertChallenge(owner, "BIND", code);
            // 绑定码只能由对应站主用于验证申请的地址，不能作为未登录重置凭据。
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, code, next), BAD_REQUEST);
            var verification = Map.of("email", email, "code", code);
            var verified = expect(PUT, BIND, owner.headers(), verification, OK).path("data");
            assertTrue(verified.path("bound").asBoolean());
            assertTrue(verified.path("maskedEmail").asText().contains("*"));
            assertFalse(verified.toString().contains(email));
            assertEquals(verified, info(owner));
            expect(PUT, BIND, owner.headers(), verification, BAD_REQUEST);
            assertNoChallenges(owner);
        }
    }

    @Test
    void publicIssuanceOnlyDeliversToVerifiedAddressAndKeepsTheSameReply() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            bind(owner, email);
            String different = UUID.randomUUID() + "@example.test";
            var mismatch = requestReset(owner, different);
            var missing = expect(POST, RESET + "/code", writeHeaders(),
                    Map.of("username", "missing-" + UUID.randomUUID(), "email", email), OK);
            assertTrue(mismatch.equals(missing));
            assertTrue(MAIL.messages(different).isEmpty());
            assertEquals(1, MAIL.messages(email).size());
            assertNoChallenges(owner);

            assertTrue(mismatch.equals(requestReset(owner, email)));
            assertTrue(mismatch.equals(requestReset(owner, email)));
            assertEquals(2, MAIL.messages(email).size());
            var code = MAIL.codeFor(email, "重置写作台密码");
            assertChallenge(owner, "RESET", code);
            expect(PUT, BIND, owner.headers(), Map.of("email", email, "code", code), BAD_REQUEST);
        }
    }

    @Test
    void oneConcurrentResetWinsAndBothPreviousLoginsAreRevoked() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            bind(owner, email);
            var secondSession = writeHeaders();
            var login = post(SESSION, Map.of("username", username(owner), "password", original));
            assertEquals(OK, login.getStatusCode());
            secondSession.set(HttpHeaders.COOKIE, login.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0]);
            requestReset(owner, email);
            String code = MAIL.codeFor(email, "重置写作台密码");
            for (String invalid : List.of(original, "短".repeat(11), "长".repeat(25))) {
                expect(POST, RESET, writeHeaders(), resetBody(owner, email, code, invalid), BAD_REQUEST);
            }
            String another = UUID.randomUUID().toString();
            var first = resetBody(owner, email, code, next);
            var second = resetBody(owner, email, code, another);
            var task = CompletableFuture.supplyAsync(() -> post(RESET, first));
            var b = post(RESET, second);
            var a = task.get(20, TimeUnit.SECONDS);
            assertTrue((a.getStatusCode() == OK && b.getStatusCode() == BAD_REQUEST)
                    || (b.getStatusCode() == OK && a.getStatusCode() == BAD_REQUEST));
            var success = a.getStatusCode() == OK ? a : b;
            assertEquals("0000", success.getBody().path("code").asText());
            assertTrue(success.getBody().path("data").isNull());
            assertNoChallenges(owner);
            expect(GET, SESSION, owner.headers(), null, UNAUTHORIZED);
            expect(GET, SESSION, secondSession, null, UNAUTHORIZED);
            expect(POST, SESSION, writeHeaders(), Map.of("username", username(owner), "password", original), UNAUTHORIZED);
            String winner = a.getStatusCode() == OK ? next : another;
            expect(POST, SESSION, writeHeaders(), Map.of("username", username(owner), "password", winner), OK);
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, code, original), BAD_REQUEST);
        }
    }

    @Test
    void incorrectAttemptsCommitEvenWhenRequestIsRejected() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            bind(owner, email);
            requestReset(owner, email);
            var code = MAIL.codeFor(email, "重置写作台密码");
            String otherCode = (code.charAt(0) == '0' ? "1" : "0") + code.substring(1);
            for (int remaining = 4; remaining >= 0; remaining--) {
                expect(POST, RESET, writeHeaders(), resetBody(owner, email, otherCode, next), BAD_REQUEST);
                assertEquals(remaining, db.queryForObject("""
                        SELECT attempts_left FROM admin_recovery_challenge
                        WHERE admin_id=? AND purpose='RESET'
                        """, Integer.class, owner.id()));
            }
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, code, next), BAD_REQUEST);
            expect(GET, SESSION, owner.headers(), null, OK);
        }
    }

    @Test
    void resendingReplacesUnexpiredCodeAndChangingPasswordInvalidatesTheLatestOne() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            bind(owner, email);
            requestReset(owner, email);
            String first = MAIL.codeFor(email, "重置写作台密码");
            // 冷却期已过，第一封邮件仍在原来的 15 分钟有效期之内。
            assertEquals(1, db.update("""
                    UPDATE admin_recovery_challenge SET created_at=UTC_TIMESTAMP(6) - INTERVAL 2 MINUTE,
                        expires_at=UTC_TIMESTAMP(6) + INTERVAL 13 MINUTE WHERE admin_id=? AND purpose='RESET'
                    """, owner.id()));
            requestReset(owner, email);
            String latest = MAIL.codeFor(email, "重置写作台密码", first);
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, first, next), BAD_REQUEST);
            assertChallenge(owner, "RESET", latest);
            String changed = UUID.randomUUID().toString();
            expect(PUT, "/api/v1/admin/password", owner.headers(),
                    Map.of("currentPassword", original, "newPassword", changed), OK);
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, latest, next), BAD_REQUEST);
            expect(POST, SESSION, writeHeaders(), Map.of("username", username(owner), "password", changed), OK);
        }
    }

    @Test
    void expiredCodeAndPreviousAddressCannotResetAfterRebinding() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http, original)) {
            bind(owner, email);
            requestReset(owner, email);
            String expired = MAIL.codeFor(email, "重置写作台密码");
            assertEquals(1, db.update("""
                    UPDATE admin_recovery_challenge SET created_at=UTC_TIMESTAMP(6) - INTERVAL 16 MINUTE,
                        expires_at=UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE admin_id=? AND purpose='RESET'
                    """, owner.id()));
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, expired, next), BAD_REQUEST);
            requestReset(owner, email);
            String latest = MAIL.codeFor(email, "重置写作台密码", expired);
            String replacement = UUID.randomUUID() + "@example.test";
            bind(owner, replacement);
            assertNoChallenges(owner);
            expect(POST, RESET, writeHeaders(), resetBody(owner, email, latest, next), BAD_REQUEST);
            requestReset(owner, email);
            assertEquals(3, MAIL.messages(email).size());
            expect(GET, SESSION, owner.headers(), null, OK);
        }
    }

    private void bind(AdminHttpFixture owner, String address) throws Exception {
        expect(POST, BIND + "/code", owner.headers(), Map.of("email", address, "currentPassword", original), OK);
        String code = MAIL.codeFor(address, "绑定写作台找回邮箱");
        expect(PUT, BIND, owner.headers(), Map.of("email", address, "code", code), OK);
        assertEquals(address, db.queryForObject(
                "SELECT email FROM admin_recovery_email WHERE admin_id=?", String.class, owner.id()));
    }

    private void assertChallenge(AdminHttpFixture owner, String purpose, String code) {
        String hash = db.queryForObject(
                "SELECT code_hash FROM admin_recovery_challenge WHERE admin_id=? AND purpose=?",
                String.class, owner.id(), purpose);
        assertTrue(passwords.matches(code, hash));
        assertEquals(900, db.queryForObject("""
                SELECT TIMESTAMPDIFF(SECOND, created_at, expires_at) FROM admin_recovery_challenge
                WHERE admin_id=? AND purpose=?
                """, Integer.class, owner.id(), purpose));
    }

    private void assertNoChallenges(AdminHttpFixture owner) {
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM admin_recovery_challenge WHERE admin_id=?",
                Integer.class, owner.id()));
    }

    private String username(AdminHttpFixture owner) {
        return admins.findById(owner.id()).getUsername();
    }

    private JsonNode info(AdminHttpFixture owner) {
        return expect(GET, BIND, owner.headers(), null, OK).path("data");
    }

    private JsonNode requestReset(AdminHttpFixture owner, String address) {
        return expect(POST, RESET + "/code", writeHeaders(),
                Map.of("username", username(owner), "email", address), OK);
    }

    private Map<String, String> resetBody(AdminHttpFixture owner, String address, String code, String value) {
        return Map.of("username", username(owner), "email", address, "code", code, "newPassword", value);
    }

    private ResponseEntity<JsonNode> post(String path, Object body) {
        return http.exchange(path, POST, new HttpEntity<>(body, writeHeaders()), JsonNode.class);
    }

    private JsonNode expect(HttpMethod method, String path, HttpHeaders headers, Object body, HttpStatus expected) {
        var result = http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
        assertEquals(expected, result.getStatusCode(), () -> method + " " + path);
        assertEquals("no-store", result.getHeaders().getCacheControl());
        if (expected == OK) assertEquals("0000", result.getBody().path("code").asText());
        return result.getBody();
    }
}
