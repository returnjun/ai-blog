package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.domain.identity.service.AdminIdentityService;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpStatus.*;

/** 使用独立测试账号、真实 MySQL 及不同浏览器会话覆盖站主改密流程。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminPasswordHttpIT {
    private static final String ADMIN = "/api/v1/admin/session";
    private static final String READER = "/api/v1/reader/session";
    @Autowired private TestRestTemplate http;
    @Autowired private IAdminUserDao admins;
    @Autowired private IPasswordHash passwords;
    @Autowired private AdminIdentityService identities;
    @Autowired private JdbcTemplate db;
    private final String original = UUID.randomUUID().toString();

    @Test
    void invalidRequestsLeaveCredentialsAndSessionUntouched() {
        try (var admin = AdminHttpFixture.create(admins, http, original)) {
            String name = admins.findById(admin.id()).getUsername();
            var before = admins.findEnabledByUsername(name);
            String next = UUID.randomUUID().toString();
            assertEquals(UNAUTHORIZED, change(AdminHttpFixture.writeHeaders(), original, next).getStatusCode());
            HttpHeaders missingMarker = admin.headers();
            missingMarker.remove("X-Blog-Request");
            assertEquals(FORBIDDEN, change(missingMarker, original, next).getStatusCode());
            assertEquals(BAD_REQUEST, change(admin.headers(), next, original).getStatusCode());
            for (String invalid : List.of(original, " ", " ".repeat(12), "a".repeat(11), "😀".repeat(11),
                    "中".repeat(25), "a".repeat(73), original + "\n")) {
                var rejected = change(admin.headers(), original, invalid);
                assertEquals(BAD_REQUEST, rejected.getStatusCode());
                assertEquals("0002", rejected.getBody().path("code").asText());
                assertFalse(rejected.getBody().toString().contains(original));
            }
            var after = admins.findEnabledByUsername(name);
            assertEquals(before.getUpdatedAt(), after.getUpdatedAt());
            assertTrue(before.getPasswordHash().equals(after.getPasswordHash()));
            assertSession(ADMIN, admin.headers(), OK);
        }
    }

    @Test
    void rotatingPasswordRevokesBothOwnerLoginsAndPreservesReaderCookieAndStoredPassword() {
        String email = UUID.randomUUID() + "@example.test";
        String readerPassword = UUID.randomUUID().toString();
        db.update("INSERT INTO reader_account(email,nickname,status,password_hash) VALUES(?,?,'ACTIVE',?)",
                email, "读者", passwords.encode(readerPassword));
        try (var admin = AdminHttpFixture.create(admins, http, original)) {
            var before = admins.findById(admin.id());
            String name = before.getUsername();
            HttpHeaders otherBrowser = loggedIn(ADMIN, name, original);
            HttpHeaders reader = loggedIn(READER, email, readerPassword);
            HttpHeaders sameBrowser = admin.headers();
            sameBrowser.set(HttpHeaders.COOKIE, sameBrowser.getFirst(HttpHeaders.COOKIE)
                    + "; " + reader.getFirst(HttpHeaders.COOKIE));
            String next = " " + "新".repeat(23) + "a "; // 72 个 UTF-8 字节，保留首尾空格。
            var saved = change(sameBrowser, original, next);
            assertEquals(OK, saved.getStatusCode());
            assertEquals("0000", saved.getBody().path("code").asText());
            assertTrue(saved.getBody().path("data").isNull());
            assertEquals("no-store", saved.getHeaders().getCacheControl());
            assertFalse(saved.getBody().toString().contains(original));
            assertFalse(saved.getBody().toString().contains(next));
            assertFalse(identities.initializeIfEmpty(name, original));
            var stored = admins.findEnabledByUsername(name);
            assertNotEquals(before.getUpdatedAt(), stored.getUpdatedAt());
            assertTrue(passwords.matches(next, stored.getPasswordHash()));
            assertSession(ADMIN, sameBrowser, UNAUTHORIZED);
            assertSession(ADMIN, otherBrowser, UNAUTHORIZED);
            assertSession(READER, sameBrowser, OK);
            assertEquals(UNAUTHORIZED, login(ADMIN, name, original).getStatusCode());
            assertSession(ADMIN, loggedIn(ADMIN, name, next), OK);
        } finally {
            db.update("DELETE FROM reader_account WHERE email = ?", email);
        }
    }

    @Test
    void concurrentChangesFromTwoSessionsCannotOverwriteTheWinner() throws Exception {
        try (var admin = AdminHttpFixture.create(admins, http, original)) {
            String name = admins.findById(admin.id()).getUsername();
            HttpHeaders other = loggedIn(ADMIN, name, original);
            String a = UUID.randomUUID().toString();
            String b = UUID.randomUUID().toString();
            var task = CompletableFuture.supplyAsync(() -> change(admin.headers(), original, a).getStatusCode());
            var second = change(other, original, b).getStatusCode();
            var first = task.get(20, TimeUnit.SECONDS);
            assertTrue(first == OK || second == OK);
            assertTrue(List.of(CONFLICT, UNAUTHORIZED).contains(first == OK ? second : first));
            String hash = admins.findEnabledByUsername(name).getPasswordHash();
            assertTrue(passwords.matches(first == OK ? a : b, hash));
            assertFalse(passwords.matches(first == OK ? b : a, hash));
        }
    }

    private ResponseEntity<JsonNode> change(HttpHeaders headers, String current, String next) {
        return http.exchange("/api/v1/admin/password", HttpMethod.PUT, new HttpEntity<>(
                Map.of("currentPassword", current, "newPassword", next), headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> login(String path, String account, String password) {
        var credentials = Map.of(ADMIN.equals(path) ? "username" : "email", account, "password", password);
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(credentials, AdminHttpFixture.writeHeaders()), JsonNode.class);
    }

    private HttpHeaders loggedIn(String path, String account, String password) {
        var response = login(path, account, password);
        assertEquals(OK, response.getStatusCode());
        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        var headers = AdminHttpFixture.writeHeaders();
        headers.set(HttpHeaders.COOKIE, cookie.split(";", 2)[0]);
        return headers;
    }

    private void assertSession(String path, HttpHeaders headers, HttpStatus expected) {
        assertEquals(expected, http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getStatusCode());
    }
}
