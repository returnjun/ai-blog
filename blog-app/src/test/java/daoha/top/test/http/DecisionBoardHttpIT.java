package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DecisionBoardHttpIT {
    private static final String ROOT = "/api/v1/decisions";
    @TempDir static Path uploadDirectory;
    @DynamicPropertySource
    static void isolatedUploads(DynamicPropertyRegistry properties) {
        properties.add("personal-site.upload-dir", () -> uploadDirectory.toString());
    }
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired IAdminUserDao admins;
    @Autowired IPasswordHash passwords;
    private final String suffix = UUID.randomUUID() + "@example.org";
    private final String secret = UUID.randomUUID().toString();
    private final HttpHeaders guest = AdminHttpFixture.writeHeaders();
    private AdminHttpFixture admin;
    private HttpHeaders alice, bob;

    @BeforeEach void start() {
        admin = AdminHttpFixture.create(admins, http);
        String hash = passwords.encode(secret);
        alice = login("a", "山茶", hash);
        bob = login("b", "云朵", hash);
    }

    private HttpHeaders login(String prefix, String nickname, String hash) {
        String email = prefix + suffix;
        jdbc.update("INSERT INTO reader_account(email,nickname,status,password_hash) VALUES(?,?,'ACTIVE',?)",
                email, nickname, hash);
        var response = http.exchange("/api/v1/reader/session", POST,
                new HttpEntity<>(Map.of("email", email, "password", secret), guest), JsonNode.class);
        assertEquals(200, response.getStatusCode().value());
        var headers = AdminHttpFixture.writeHeaders();
        headers.set(HttpHeaders.COOKIE, response.getHeaders().getFirst(HttpHeaders.SET_COOKIE).split(";", 2)[0]);
        return headers;
    }

    @AfterEach void cleanup() {
        if (admin == null) return;
        String ids = "SELECT id FROM reader_account WHERE email IN (?,?)";
        jdbc.update("DELETE FROM decision_photo WHERE decision_id IN (SELECT id FROM big_decision WHERE "
                + "admin_id=? OR reader_id IN (" + ids + "))", admin.id(), "a" + suffix, "b" + suffix);
        for (String table : new String[]{"decision_comment", "big_decision"}) {
            jdbc.update("DELETE FROM " + table + " WHERE admin_id=? OR reader_id IN (" + ids + ")",
                    admin.id(), "a" + suffix, "b" + suffix);
        }
        jdbc.update("DELETE FROM reader_account WHERE email IN (?,?)", "a" + suffix, "b" + suffix);
        admin.close();
    }

    private ResponseEntity<JsonNode> request(HttpHeaders actor, HttpMethod method, String path, Object body) {
        return http.exchange(ROOT + path, method, new HttpEntity<>(body, actor), JsonNode.class);
    }

    private JsonNode ok(HttpHeaders actor, HttpMethod method, String path, Object body) {
        var result = request(actor, method, path, body);
        assertEquals(200, result.getStatusCode().value(), () -> String.valueOf(result.getBody()));
        assertEquals("0000", result.getBody().path("code").asText());
        return result.getBody().path("data");
    }

    private Map<String, Object> post(String date) {
        return Map.of("date", date, "title", " 换一台显示器 ", "detail", "第一行\r\n第二行",
                "nickname", "冒名", "adminId", admin.id());
    }

    private ResponseEntity<JsonNode> publishPhotos(HttpHeaders actor, byte[]... files) {
        var data = new LinkedMultiValueMap<String, Object>();
        data.add("date", "2026-10-09");
        data.add("title", "决定买台显示器");
        for (byte[] bytes : files) {
            data.add("images", new ByteArrayResource(bytes) {
                @Override public String getFilename() { return "screen.png"; }
            });
        }
        var headers = new HttpHeaders();
        headers.putAll(actor);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return request(headers, POST, "", data);
    }

    private byte[] photo(String format) throws Exception {
        var image = new BufferedImage(15, 10, BufferedImage.TYPE_INT_RGB);
        image.setRGB(4, 5, 0x426a92);
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, bytes));
        return bytes.toByteArray();
    }

    @Test void staleBoardCannotPostImagesDecisionsOrCommentsAsAnotherAccount() throws Exception {
        String header = "X-Blog-Expected-Author";
        String key = ok(alice, GET, "", null).at("/viewer/actorKey").asText();
        assertTrue(key.startsWith("READER:"));
        assertNotEquals(key, ok(bob, GET, "", null).at("/viewer/actorKey").asText());
        var stale = AdminHttpFixture.writeHeaders();
        stale.set(HttpHeaders.COOKIE, bob.getFirst(HttpHeaders.COOKIE));
        stale.set(header, key);
        var rejected = request(stale, POST, "?as=READER", post("2026-10-09"));
        assertEquals(409, rejected.getStatusCode().value());
        assertTrue(rejected.getBody().path("info").asText().contains("账号已切换"));
        assertEquals(409, publishPhotos(stale, photo("png")).getStatusCode().value());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM big_decision d JOIN reader_account r "
                + "ON r.id=d.reader_id WHERE r.email=?", Integer.class, "b" + suffix));

        alice.set(header, key);
        var created = ok(alice, POST, "?as=READER", post("2026-10-09"));
        assertFalse(created.path("author").has("actorKey"));
        long id = created.path("id").asLong();
        String thread = "/" + id + "/comments?as=READER";
        assertEquals(409, request(stale, POST, thread, Map.of("body", "旧页面留言")).getStatusCode().value());
        assertEquals(409, request(stale, DELETE, "/" + id + "?as=READER", null).getStatusCode().value());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM decision_comment WHERE decision_id=?", Integer.class, id));
        assertEquals("山茶", ok(alice, POST, thread, Map.of("body", "已切回")).at("/author/nickname").asText());
        assertEquals(200, publishPhotos(alice, photo("png")).getStatusCode().value());

        var owner = admin.headers();
        String ownerKey = ok(owner, GET, "?as=OWNER", null).at("/viewer/actorKey").asText();
        assertTrue(ownerKey.startsWith("OWNER:"));
        owner.set(header, key);
        assertEquals(409, request(owner, POST, "?as=OWNER", post("2026-10-09")).getStatusCode().value());
        owner.set(header, ownerKey);
        assertTrue(ok(owner, POST, "?as=OWNER", post("2026-10-09")).at("/author/owner").asBoolean());
    }

    @Test void onlyPublishedDecisionPhotosCanBeRead() throws Exception {
        byte[] png = photo("png"), jpg = photo("jpeg");
        assertEquals(401, publishPhotos(guest, png).getStatusCode().value());
        var result = publishPhotos(alice, png, jpg);
        assertEquals(200, result.getStatusCode().value(), () -> String.valueOf(result.getBody()));
        var created = result.getBody().path("data");
        long id = created.path("id").asLong();
        String url = ROOT + "/" + id + "/images/";
        assertEquals(2, created.path("images").size());
        assertEquals(url + 1, created.at("/images/0").asText());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM decision_photo WHERE decision_id=?", Integer.class, id));
        assertEquals(created.path("images"), ok(alice, GET, "?mine=true", null).at("/items/0/images"));
        var first = http.getForEntity(url + 1, byte[].class);
        assertArrayEquals(png, first.getBody());
        assertEquals("no-store", first.getHeaders().getCacheControl());
        var second = http.getForEntity(url + 2, byte[].class);
        assertEquals(MediaType.IMAGE_JPEG, second.getHeaders().getContentType());
        assertArrayEquals(jpg, second.getBody());
        assertEquals(404, http.getForEntity(url + 3, String.class).getStatusCode().value());
        assertEquals(404, request(bob, DELETE, "/" + id, null).getStatusCode().value());
        ok(alice, DELETE, "/" + id, null);
        assertEquals(404, http.getForEntity(url + 1, String.class).getStatusCode().value());
    }

    @Test void invalidPictureRollsBackTheWholeDecisionAndPriorFiles() throws Exception {
        byte[] png = photo("png");
        long before;
        try (var files = Files.list(uploadDirectory)) { before = files.count(); }
        assertEquals(400, publishPhotos(alice, png, png, png, png, png).getStatusCode().value());
        assertEquals(400, publishPhotos(alice, png, "<svg/>".getBytes()).getStatusCode().value());
        assertEquals(0, ok(alice, GET, "?mine=true", null).path("total").asInt());
        try (var files = Files.list(uploadDirectory)) { assertEquals(before, files.count()); }
    }

    @Test void timelineUsesChosenDateAndAuthorAndDoesNotExposeLoginData() {
        var created = ok(alice, POST, "", post("2024-02-29"));
        long id = created.path("id").asLong();
        assertEquals("山茶", created.at("/author/nickname").asText());
        assertFalse(created.at("/author/owner").asBoolean());
        assertEquals("换一台显示器", created.path("title").asText());
        assertEquals("第一行\n第二行", created.path("detail").asText());
        assertEquals("2024-02-29", jdbc.queryForObject("SELECT CAST(decided_on AS CHAR) FROM big_decision WHERE id=?", String.class, id));
        ok(alice, POST, "", post("2024-03-01"));
        ok(alice, POST, "", post("2024-02-28"));
        ok(bob, POST, "", post("2024-02-29"));
        var list = ok(alice, GET, "?from=2024-02-27&mine=true&pageSize=1", null);
        assertEquals(3, list.path("total").asLong());
        assertEquals("2024-03-01", list.at("/items/0/date").asText());
        assertEquals(3, list.path("days").size());
        assertEquals(1, list.at("/days/1/count").asInt());
        assertEquals(id, ok(alice, GET, "?mine=true&pageSize=1&page=2", null).at("/items/0/id").asLong());
        var filtered = ok(guest, GET, "?from=2024-02-27&date=2024-02-29", null);
        assertTrue(filtered.path("total").asLong() >= 2);
        assertEquals("2024-02-29", filtered.at("/items/0/date").asText());
        assertFalse(filtered.at("/items/0/author/removable").asBoolean());
        for (String field : new String[]{"readerId", "adminId", "email", "passwordHash"}) assertNull(filtered.findValue(field));
        assertEquals(404, request(bob, DELETE, "/" + id, null).getStatusCode().value());
        ok(alice, DELETE, "/" + id, null);
        assertEquals(0, ok(alice, GET, "?mine=true&date=2024-02-29", null).path("total").asInt());
    }

    @Test void commentsHaveAnIndependentAuthorAndDisappearWithTheirDecision() {
        String id = "/" + ok(alice, POST, "", post("2026-10-09")).path("id").asLong();
        String other = "/" + ok(admin.headers(), POST, "", post("2026-10-12")).path("id").asLong();
        var text = Map.of("body", "  <b>期待</b>  ");
        String thread = id + "/comments";
        var reply = ok(bob, POST, thread, text);
        String tail = "/comments/" + reply.path("id").asLong();
        assertEquals("云朵", reply.at("/author/nickname").asText());
        assertEquals("<b>期待</b>", ok(guest, GET, thread, null).at("/items/0/body").asText());
        assertEquals(1, ok(alice, GET, "?mine=true", null).at("/items/0/commentCount").asInt());
        assertEquals(404, request(alice, DELETE, id + tail, null).getStatusCode().value());
        assertEquals(404, request(bob, DELETE, other + tail, null).getStatusCode().value());
        ok(bob, DELETE, id + tail, null);
        assertEquals(0, ok(guest, GET, thread, null).path("total").asInt());
        var another = ok(alice, POST, other + "/comments", text);
        ok(admin.headers(), DELETE, other + "/comments/" + another.path("id").asLong(), null);
        ok(bob, POST, thread, text);
        ok(admin.headers(), DELETE, id, null);
        assertEquals(404, request(guest, GET, thread, null).getStatusCode().value());
        assertEquals(404, request(bob, POST, thread, text).getStatusCode().value());
    }

    @Test void rejectsUntrustedWritesAndUsesOnlyAnActiveSession() {
        var valid = post("2026-12-01");
        assertEquals(401, request(guest, POST, "", valid).getStatusCode().value());
        assertEquals(401, request(guest, GET, "?mine=true", null).getStatusCode().value());
        assertEquals(401, request(alice, POST, "?as=OWNER", valid).getStatusCode().value());
        assertEquals(401, request(guest, POST, "/1/comments", Map.of("body","内容")).getStatusCode().value());
        var unsafe = new HttpHeaders();
        unsafe.set(HttpHeaders.COOKIE, alice.getFirst(HttpHeaders.COOKIE));
        assertEquals(403, request(unsafe, POST, "", valid).getStatusCode().value());
        assertEquals(400, request(alice, POST, "", post("2025-02-29")).getStatusCode().value());
        assertEquals(400, request(alice, POST, "", Map.of("title", "  ", "date", "2026-01-01")).getStatusCode().value());
        assertEquals(400, request(alice, GET, "?page=0", null).getStatusCode().value());
        assertEquals(400, request(alice, GET, "?date=2026-02-31", null).getStatusCode().value());
        var both = AdminHttpFixture.writeHeaders();
        both.set(HttpHeaders.COOKIE, alice.getFirst(HttpHeaders.COOKIE) + "; " + admin.headers().getFirst(HttpHeaders.COOKIE));
        assertEquals("READER", ok(both, GET, "", null).at("/viewer/role").asText());
        assertTrue(ok(both, POST, "?as=OWNER", valid).at("/author/owner").asBoolean());
        assertEquals(0, ok(both, GET, "?mine=true&as=READER", null).path("total").asLong());
        jdbc.update("UPDATE reader_account SET status='DISABLED' WHERE email=?", "a" + suffix);
        assertEquals(401, request(both, POST, "?as=READER", valid).getStatusCode().value());
    }

    @Test void concurrentWritesShareOneLimitEvenAfterWithdrawal() {
        var id = ok(alice, POST, "", post("2026-04-01")).path("id").asLong();
        ok(alice, DELETE, "/" + id, null);
        var start = new CountDownLatch(1);
        var writes = IntStream.range(0, 6).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
            try { start.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            return request(alice, POST, "", post("2026-04-02")).getStatusCode().value();
        })).toList();
        start.countDown();
        var codes = writes.stream().map(CompletableFuture::join).toList();
        assertEquals(4, codes.stream().filter(code -> code == 200).count(), codes.toString());
        assertEquals(2, codes.stream().filter(code -> code == 429).count(), codes.toString());
    }
}
