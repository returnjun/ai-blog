package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 真实 MySQL、HTTP、读者 Cookie 和站主 Cookie 分别验证公开、本人、审核三种视角。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscussionHttpIT {
    private static final String ADMIN = "/api/v1/admin";
    private static final String READER = "/api/v1/reader";
    private static final String ARTICLES = ADMIN + "/articles";
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired IAdminUserDao admins;
    @Autowired IPasswordHash passwords;
    private AdminHttpFixture author;
    private final List<String> emails = new ArrayList<>();
    private final String slug = "discussion-it-" + UUID.randomUUID();
    private final String listing = "/api/v1/articles/" + slug + "/comments";
    private final String mine = READER + "/articles/" + slug + "/comments";

    @BeforeEach void setUp() { author = AdminHttpFixture.create(admins, http); }

    @AfterEach void removeFixture() {
        if (author != null) {
            jdbc.update("DELETE c FROM article_comment c JOIN article a ON a.id=c.article_id WHERE a.owner_id=?", author.id());
            jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
            author.close();
        }
        for (String email : emails) {
            jdbc.update("DELETE s FROM reader_session s JOIN reader_account r ON r.id=s.reader_id WHERE r.email=?", email);
            jdbc.update("DELETE FROM reader_account WHERE email=?", email);
        }
    }

    /** 为讨论测试建立独立的已验证账号，登录入口和生成的 Cookie 使用真实业务流程。 */
    private HttpHeaders reader(String nickname) {
        String email = UUID.randomUUID() + "@example.org";
        String password = UUID.randomUUID().toString();
        emails.add(email);
        jdbc.update("INSERT INTO reader_account(email,nickname,status,password_hash) VALUES(?,?,'ACTIVE',?)",
                email, nickname, passwords.encode(password));
        var login = call(AdminHttpFixture.writeHeaders(), POST, READER + "/session", Map.of("email", email, "password", password));
        ok(login);
        String cookie = login.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        HttpHeaders headers = AdminHttpFixture.writeHeaders();
        headers.set(HttpHeaders.COOKIE, cookie.split(";", 2)[0]);
        return headers;
    }

    @Test void switchedReaderCannotPostReadOrWithdrawFromAnOldTabEvenWithTheSameNickname() {
        var alice = reader("同名读者");
        var bob = reader("同名读者");
        String path = draft("TECH");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        long aliceId = ok(call(alice, GET, READER + "/session", null)).path("id").asLong();
        long bobId = ok(call(bob, GET, READER + "/session", null)).path("id").asLong();
        assertNotEquals(aliceId, bobId);
        String header = "X-Blog-Expected-Author";
        bob.set(header, "READER:" + aliceId);
        var denied = call(bob, POST, mine, Map.of("body", "旧标签页的草稿"));
        assertStatus(409, denied);
        assertTrue(denied.getBody().path("info").asText().contains("账号已切换"));
        assertStatus(409, call(bob, GET, mine, null));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM article_comment WHERE reader_id=?", Integer.class, bobId));

        alice.set(header, "READER:" + aliceId);
        long id = ok(call(alice, POST, mine, Map.of("body", "原账号提交"))).path("id").asLong();
        assertEquals(aliceId, jdbc.queryForObject("SELECT reader_id FROM article_comment WHERE id=?", Long.class, id));
        assertEquals(1, total(call(alice, GET, mine, null)));
        assertStatus(409, call(bob, DELETE, READER + "/comments/" + id, null));
        assertEquals("PENDING", dbStatus(id));
        ok(call(alice, DELETE, READER + "/comments/" + id, null));
        assertEquals("WITHDRAWN", dbStatus(id));
    }

    @Test void readerAndModeratorSeeOnlyTheirOwnScopeAndPublishedCounts() {
        var alice = reader("读者甲");
        var bob = reader("读者乙");
        var guest = AdminHttpFixture.writeHeaders();
        String path = draft("TECH");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        assertTrue(ok(call(guest, GET, listing, null)).path("open").asBoolean());
        assertStatus(401, call(guest, POST, mine, Map.of("body","没有登录")));
        assertStatus(401, call(author.headers(), POST, mine, Map.of("body","只有管理会话")));
        assertStatus(401, call(alice, GET, ADMIN + "/comments", null));

        var pending = ok(call(alice, POST, mine, Map.of("body", " 第一条意见 ", "readerId", 0)));
        long id = pending.path("id").asLong();
        assertEquals("读者甲", pending.path("nickname").asText());
        assertEquals("第一条意见", pending.path("body").asText());
        assertFalse(pending.has("email"));
        assertEquals("PENDING", dbStatus(id));
        assertEquals(1, total(call(alice, GET, mine, null)));
        assertEquals(0, total(call(bob, GET, mine, null)));
        assertEquals(0, total(call(guest, GET, listing, null)));
        assertStatus(404, call(bob, DELETE, READER + "/comments/" + id, null));
        assertEquals(1, total(call(author.headers(), GET, ADMIN + "/comments", null)));

        var unsafe = new HttpHeaders();
        unsafe.putAll(alice);
        unsafe.remove("X-Blog-Request");
        assertStatus(403, call(unsafe, POST, mine, Map.of("body","缺少同源写入标识")));
        assertStatus(400, call(alice, POST, mine, Map.of("body","  ")));
        long rejected = ok(call(bob, POST, mine, Map.of("body","待驳回记录"))).path("id").asLong();
        ok(call(author.headers(), PUT, ADMIN + "/comments/" + rejected + "/status", Map.of("status","REJECTED")));
        assertEquals("REJECTED", ok(call(bob, GET, mine, null)).path("items").get(0).path("status").asText());
        assertEquals(0, total(call(guest, GET, listing, null)));

        String moderation = ADMIN + "/comments/" + id + "/status";
        try (var otherOwner = AdminHttpFixture.create(admins, http)) {
            assertEquals(0, total(call(otherOwner.headers(), GET, ADMIN + "/comments", null)));
            assertStatus(404, call(otherOwner.headers(), PUT, moderation, Map.of("status","APPROVED")));
            assertStatus(404, call(otherOwner.headers(), PUT, path + "/comments/settings", Map.of("open", false)));
        }
        ok(call(author.headers(), PUT, moderation, Map.of("status","APPROVED")));
        assertEquals("APPROVED", dbStatus(id));
        assertEquals(1, total(call(guest, GET, listing, null)));
        ok(call(author.headers(), PUT, path + "/comments/settings", Map.of("open", false)));
        assertStatus(409, call(bob, POST, mine, Map.of("body","已关闭")));
        assertEquals(1, total(call(guest, GET, listing, null)));
        ok(call(author.headers(), PUT, moderation, Map.of("status","HIDDEN")));
        assertEquals("HIDDEN", dbStatus(id));
        assertEquals(0, total(call(guest, GET, listing, null)));
        ok(call(alice, DELETE, READER + "/comments/" + id, null));
        assertEquals("WITHDRAWN", dbStatus(id));
        assertEquals(0, total(call(alice, GET, mine, null)));
        assertStatus(409, call(author.headers(), PUT, moderation, Map.of("status","APPROVED")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TECH", "LIFE", "DIARY", "PAGE"})
    void allArticleTypesAcceptNewCommentsByDefault(String type) {
        String path = draft(type);
        assertSetting(path, true);
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        assertSetting(path, true);
        assertOpen(ok(call(AdminHttpFixture.writeHeaders(), GET, listing, null)), true);
        long id = ok(call(reader("新文章读者"), POST, mine, Map.of("body", "新文章的第一条留言"))).path("id").asLong();
        assertEquals("PENDING", dbStatus(id));
    }

    @Test void closingOneDraftSurvivesEditsAndPublicationUntilOwnerReopensIt() {
        var reader = reader("日记读者");
        var guest = AdminHttpFixture.writeHeaders();
        String path = draft("DIARY");
        String otherSlug = slug + "-other";
        long otherId = ok(call(author.headers(), POST, ARTICLES, Map.of("slug", otherSlug, "articleType", "DIARY",
                "title", "同一站主的另一篇文章", "bodyMarkdown", "正文", "visibility", "PUBLIC"))).path("id").asLong();
        ok(call(author.headers(), POST, ARTICLES + "/" + otherId + "/publish", Map.of("version", 0)));

        assertOpen(ok(call(author.headers(), PUT, path + "/comments/settings", Map.of("open", false))), false);
        assertSetting(path, false);
        ok(call(author.headers(), PUT, path, article("TECH","PUBLIC",0)));
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 1)));
        assertSetting(path, false);
        assertOpen(ok(call(guest, GET, listing, null)), false);
        assertStatus(409, call(reader, POST, mine, Map.of("body", "已关闭的评论不应保存")));
        assertEquals(0, total(call(reader, GET, mine, null)));
        assertOpen(ok(call(guest, GET, "/api/v1/articles/" + otherSlug + "/comments", null)), true);

        ok(call(author.headers(), POST, path + "/offline", Map.of("version", 2)));
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 3)));
        assertSetting(path, false);
        assertOpen(ok(call(guest, GET, listing, null)), false);
        assertOpen(ok(call(author.headers(), PUT, path + "/comments/settings", Map.of("open", true))), true);
        assertSetting(path, true);
        assertOpen(ok(call(guest, GET, listing, null)), true);
        long id = ok(call(reader, POST, mine, Map.of("body", "重新开放后可留言"))).path("id").asLong();
        assertEquals("PENDING", dbStatus(id));
    }

    @Test void openCommentsRequireAnExistingPublicPublishedArticleOutsideTrash() {
        var reader = reader("可见性读者");
        var guest = AdminHttpFixture.writeHeaders();
        hidden(reader);
        String path = draft("DIARY");
        assertSetting(path, true);
        hidden(reader);
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        long id = ok(call(reader, POST, mine, Map.of("body","可阅读讨论"))).path("id").asLong();
        ok(call(author.headers(), PUT, ADMIN + "/comments/" + id + "/status", Map.of("status","APPROVED")));
        ok(call(author.headers(), PUT, path, article("DIARY","PRIVATE",1)));
        hidden(reader);
        ok(call(author.headers(), PUT, path, article("DIARY","PUBLIC",2)));
        assertEquals(1, total(call(guest, GET, listing, null)));
        ok(call(author.headers(), POST, path + "/offline", Map.of("version",3)));
        hidden(reader);
        ok(call(author.headers(), POST, path + "/publish", Map.of("version",4)));
        ok(call(author.headers(), POST, path + "/trash", Map.of("version",5)));
        hidden(reader);
        ok(call(author.headers(), POST, path + "/restore", Map.of("version",6)));
        assertSetting(path, true);
        assertEquals(1, total(call(guest, GET, listing, null)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article_comment c JOIN article a ON a.id=c.article_id " +
                "WHERE a.owner_id=? AND a.slug=?", Integer.class, author.id(), slug));
    }

    @Test void concurrentSubmissionsUseOneQuotaIncludingWithdrawnComments() {
        var reader = reader("频率测试读者");
        String path = draft("LIFE");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version",0)));
        long withdrawn = ok(call(reader, POST, mine, Map.of("body","可撤回留言"))).path("id").asLong();
        ok(call(reader, DELETE, READER + "/comments/" + withdrawn, null));
        var start = new CountDownLatch(1);
        var attempts = new ArrayList<CompletableFuture<Integer>>();
        for (int i = 0; i < 6; i++) {
            attempts.add(CompletableFuture.supplyAsync(() -> {
                try { start.await(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return call(reader, POST, mine, Map.of("body","并行留言")).getStatusCode().value();
            }));
        }
        start.countDown();
        var codes = attempts.stream().map(CompletableFuture::join).toList();
        assertEquals(4, codes.stream().filter(status -> status == 200).count(), codes.toString());
        assertEquals(2, codes.stream().filter(status -> status == 429).count(), codes.toString());
        assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM article_comment c JOIN article a ON a.id=c.article_id " +
                "WHERE a.slug=?", Integer.class, slug));
    }

    private void hidden(HttpHeaders reader) {
        assertStatus(404, call(AdminHttpFixture.writeHeaders(), GET, listing, null));
        assertStatus(404, call(reader, GET, mine, null));
        assertStatus(404, call(reader, POST, mine, Map.of("body","不应保存")));
    }

    private void assertSetting(String path, boolean expected) {
        assertOpen(ok(call(author.headers(), GET, path + "/comments/settings", null)), expected);
        assertEquals(expected ? 1 : 0, jdbc.queryForObject("SELECT comments_open FROM article WHERE owner_id=? AND slug=?",
                Integer.class, author.id(), slug));
    }

    private void assertOpen(JsonNode data, boolean expected) {
        assertTrue(data.path("open").isBoolean(), data::toString);
        assertEquals(expected, data.get("open").booleanValue());
    }

    private String draft(String type) {
        return ARTICLES + "/" + ok(call(author.headers(), POST, ARTICLES, article(type,"PUBLIC",0))).path("id").asLong();
    }

    private Map<String,Object> article(String type, String visibility, int version) {
        return Map.of("slug", slug, "articleType", type, "title", "评论测试文章", "bodyMarkdown", "正文",
                "visibility", visibility, "version", version);
    }

    private String dbStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM article_comment WHERE id=?", String.class, id);
    }

    private ResponseEntity<JsonNode> call(HttpHeaders headers, HttpMethod method, String path, Object input) {
        return http.exchange(path, method, new HttpEntity<>(input, headers), JsonNode.class);
    }

    private long total(ResponseEntity<JsonNode> response) { return ok(response).path("total").asLong(-1); }

    private JsonNode ok(ResponseEntity<JsonNode> response) {
        assertStatus(200, response);
        assertEquals("0000", response.getBody().path("code").textValue());
        return response.getBody().path("data");
    }

    private void assertStatus(int status, ResponseEntity<JsonNode> response) {
        assertEquals(status, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
        assertNotNull(response.getBody());
    }
}
