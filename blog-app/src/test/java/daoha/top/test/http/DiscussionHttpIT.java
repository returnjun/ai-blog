package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.identity.adapter.port.IPasswordHash;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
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
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;

/** 通过真实 MySQL、HTTP 和独立会话验证公开讨论、读者撤回及站主管理。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscussionHttpIT {
    private static final String ADMIN = "/api/v1/admin";
    private static final String READER = "/api/v1/reader";
    private static final String ARTICLES = ADMIN + "/articles";
    private static final String MANAGE = ADMIN + "/comments";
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
        assertEquals("PUBLISHED", dbStatus(id));
        ok(call(alice, DELETE, READER + "/comments/" + id, null));
        assertEquals("WITHDRAWN", dbStatus(id));
        assertStatus(404, call(alice, DELETE, READER + "/comments/" + id, null));
        assertStatus(404, call(author.headers(), DELETE, MANAGE + "/" + id, null));
        assertAbsentFromAllLists(alice);
    }

    @Test void commentIsPublicImmediatelyAndOnlyTheActualAuthorCanWithdrawIt() {
        var alice = reader("同名读者");
        var bob = reader("同名读者");
        var guest = AdminHttpFixture.writeHeaders();
        String path = draft("TECH");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        assertTrue(ok(call(guest, GET, listing, null)).path("open").asBoolean());
        assertStatus(401, call(guest, POST, mine, Map.of("body","没有登录")));
        assertStatus(401, call(author.headers(), POST, mine, Map.of("body","只有管理会话")));
        var unsafe = new HttpHeaders();
        unsafe.putAll(alice);
        unsafe.remove("X-Blog-Request");
        assertStatus(403, call(unsafe, POST, mine, Map.of("body","缺少同源写入标识")));
        assertStatus(400, call(alice, POST, mine, Map.of("body","  ")));

        var created = ok(call(alice, POST, mine, Map.of("body", " 第一条意见 ", "readerId", 0)));
        long id = created.path("id").asLong();
        assertEquals("同名读者", created.path("nickname").asText());
        assertEquals("第一条意见", created.path("body").asText());
        assertPublished(created, id, true);
        assertEquals("PUBLISHED", dbStatus(id));
        var visible = call(guest, GET, listing, null);
        assertEquals(1, total(visible));
        assertPublished(ok(visible).at("/items/0"), id, false);
        var ownView = call(alice, GET, listing, null);
        assertTrue(ownView.getHeaders().getOrEmpty(HttpHeaders.CACHE_CONTROL).stream()
                .anyMatch(value -> value.contains("no-store")), "包含本人标识的评论列表不能缓存");
        assertPublished(ok(ownView).at("/items/0"), id, true);
        assertPublished(ok(call(bob, GET, listing, null)).at("/items/0"), id, false);
        assertPublished(ok(call(alice, GET, mine, null)).at("/items/0"), id, true);
        assertEquals(0, total(call(bob, GET, mine, null)));
        assertStatus(401, call(guest, DELETE, READER + "/comments/" + id, null));
        assertStatus(404, call(bob, DELETE, READER + "/comments/" + id, null));
        assertEquals("PUBLISHED", dbStatus(id));

        long next = ok(call(bob, POST, mine, Map.of("body", "第二条意见"))).path("id").asLong();
        var firstPage = ok(call(alice, GET, listing + "?page=1&pageSize=1", null));
        assertEquals(2, firstPage.path("total").asLong());
        assertPublished(firstPage.at("/items/0"), next, false);
        assertPublished(ok(call(alice, GET, listing + "?page=2&pageSize=1", null)).at("/items/0"), id, true);
        ok(call(alice, DELETE, READER + "/comments/" + id, null));
        assertEquals("WITHDRAWN", dbStatus(id));
        assertEquals(0, total(call(alice, GET, mine, null)));
        assertEquals(1, total(call(guest, GET, listing, null)));
        assertPublished(ok(call(bob, GET, listing, null)).at("/items/0"), next, true);
    }

    @Test void onlyTheArticleOwnerCanDeleteAndNoOneCanReopenTheComment() {
        var alice = reader("读者甲");
        var guest = AdminHttpFixture.writeHeaders();
        String path = draft("TECH");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        long id = ok(call(alice, POST, mine, Map.of("body", "待删除的评论"))).path("id").asLong();
        String removal = MANAGE + "/" + id;
        assertStatus(401, call(alice, GET, MANAGE, null));
        assertStatus(401, call(alice, DELETE, removal, null));
        var unsafe = author.headers();
        unsafe.remove("X-Blog-Request");
        assertStatus(403, call(unsafe, DELETE, removal, null));
        try (var otherOwner = AdminHttpFixture.create(admins, http)) {
            assertEquals(0, total(call(otherOwner.headers(), GET, MANAGE, null)));
            assertStatus(404, call(otherOwner.headers(), DELETE, removal, null));
            assertStatus(404, call(otherOwner.headers(), PUT, path + "/comments/settings", Map.of("open", false)));
        }
        var managed = ok(call(author.headers(), GET, MANAGE + "?page=1&pageSize=1", null));
        assertEquals(1, managed.path("total").asLong());
        assertPublished(managed.at("/items/0"), id, false);
        ok(call(author.headers(), PUT, path + "/comments/settings", Map.of("open", false)));
        assertStatus(409, call(alice, POST, mine, Map.of("body","已关闭")));
        assertEquals(1, total(call(guest, GET, listing, null)));
        ok(call(author.headers(), DELETE, removal, null));
        assertStatus(404, call(author.headers(), DELETE, removal, null));
        assertStatus(404, call(alice, DELETE, READER + "/comments/" + id, null));
        var retired = http.exchange(removal + "/status", PUT,
                new HttpEntity<>(Map.of("status", "APPROVED"), author.headers()), String.class);
        assertTrue(List.of(404, 405).contains(retired.getStatusCode().value()), retired::toString);
        assertEquals("DELETED", dbStatus(id));
        assertAbsentFromAllLists(alice);
        assertEquals(1, deleteActivityCount(id));
    }

    @Test void archivedCommentsStayPrivateAndCannotBeChanged() {
        var member = reader("历史读者");
        String path = draft("LIFE");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        long readerId = ok(call(member, GET, READER + "/session", null)).path("id").asLong();
        jdbc.update("INSERT INTO article_comment(article_id,reader_id,body,status) " +
                "SELECT id,?,'历史非公开评论','ARCHIVED' FROM article WHERE owner_id=? AND slug=?",
                readerId, author.id(), slug);
        long id = jdbc.queryForObject("SELECT id FROM article_comment WHERE reader_id=?", Long.class, readerId);
        assertAbsentFromAllLists(member);
        assertStatus(404, call(member, DELETE, READER + "/comments/" + id, null));
        assertStatus(404, call(author.headers(), DELETE, MANAGE + "/" + id, null));
        assertEquals("ARCHIVED", dbStatus(id));
    }

    @Test void simultaneousWithdrawalAndDeletionReachExactlyOneFinalState() throws Exception {
        var member = reader("并发读者");
        String path = draft("DIARY");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version", 0)));
        long id = ok(call(member, POST, mine, Map.of("body", "同时撤回与删除"))).path("id").asLong();
        var start = new CompletableFuture<Void>();
        var withdraw = start.thenApplyAsync(ignored -> call(member, DELETE, READER + "/comments/" + id, null));
        var delete = start.thenApplyAsync(ignored -> call(author.headers(), DELETE, MANAGE + "/" + id, null));
        start.complete(null);
        CompletableFuture.allOf(withdraw, delete).get(30, TimeUnit.SECONDS);
        boolean ownerWon = delete.join().getStatusCode().value() == 200;
        ok(ownerWon ? delete.join() : withdraw.join());
        assertStatus(404, ownerWon ? withdraw.join() : delete.join());
        assertEquals(ownerWon ? "DELETED" : "WITHDRAWN", dbStatus(id));
        assertEquals(ownerWon ? 1 : 0, deleteActivityCount(id));
        assertAbsentFromAllLists(member);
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
        assertEquals("PUBLISHED", dbStatus(id));
        assertPublished(ok(call(AdminHttpFixture.writeHeaders(), GET, listing, null)).at("/items/0"), id, false);
    }

    @Test void aboutPageKeepsItsIdentityAndHasNoDiscussionEvenWithLegacyComments() {
        // 固定标识全站唯一，不触碰已有作者的独立页面。
        Assumptions.assumeTrue(jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE slug='about'", Integer.class) == 0,
                "请使用空白集成测试库验证关于我");
        var guest = AdminHttpFixture.writeHeaders();
        var editor = author.headers();
        String manage = ARTICLES + "/about", page = "/api/v1/articles/about";
        assertStatus(401, call(guest, GET, manage, null));
        assertTrue(ok(call(editor, GET, manage, null)).isNull());
        assertStatus(400, call(editor, POST, ARTICLES, Map.of("articleType","TECH","slug","about")));
        var draft = ok(call(editor, POST, ARTICLES, Map.of("slug","about","articleType","PAGE",
                "title","关于我","bodyMarkdown","第一次写下的自我介绍","visibility","PUBLIC")));
        long id = draft.path("id").asLong();
        String path = ARTICLES + "/" + id;
        assertEquals(id, ok(call(editor, GET, manage, null)).path("id").asLong());
        assertStatus(404, call(guest, GET, page, null));
        assertEquals(0, jdbc.queryForObject("SELECT comments_open FROM article WHERE id=?", Integer.class, id));
        try (var other = AdminHttpFixture.create(admins, http)) {
            assertTrue(ok(call(other.headers(), GET, manage, null)).isNull());
            assertStatus(404, call(other.headers(), GET, path, null));
        }

        ok(call(editor, POST, path + "/publish", Map.of("version",0)));
        assertStatus(400, call(editor, PUT, path, article("PAGE","PUBLIC",1)));
        var edit = Map.of("slug","about","articleType","PAGE","title","写给来访的你",
                "bodyMarkdown","这段文字来自写作台。","visibility","PUBLIC","version",1);
        ok(call(editor, PUT, path, edit));
        assertStatus(409, call(editor, PUT, path, edit));
        assertEquals("这段文字来自写作台。", ok(call(guest, GET, page, null)).path("bodyMarkdown").asText());
        assertEquals("写给来访的你", ok(call(editor, GET, manage, null)).path("title").asText());
        assertOpen(ok(call(editor, GET, path + "/comments/settings", null)), false);
        assertStatus(409, call(editor, PUT, path + "/comments/settings", Map.of("open",true)));

        // 关于页的历史留言保留在库中，即使旧数据的开关仍打开，也不能公开或继续提交。
        var member = reader("关于页读者");
        long readerId = ok(call(member, GET, READER + "/session", null)).path("id").asLong();
        jdbc.update("UPDATE article SET comments_open=TRUE WHERE id=?", id);
        jdbc.update("INSERT INTO article_comment(article_id,reader_id,body,status) VALUES(?,?,?,'PUBLISHED')",
                id, readerId, "历史留言");
        var thread = ok(call(guest, GET, page + "/comments", null));
        assertOpen(thread, false);
        assertEquals(0, thread.path("total").asLong(-1));
        assertEquals(0, thread.path("items").size());
        String personal = READER + "/articles/about/comments";
        assertEquals(0, total(call(member, GET, personal, null)));
        assertStatus(409, call(member, POST, personal, Map.of("body","不应写入")));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article_comment WHERE article_id=?", Integer.class, id));

        ok(call(editor, PUT, path, Map.of("slug","about","articleType","PAGE","title","非公开简介",
                "bodyMarkdown","私密版本","visibility","PRIVATE","version",2)));
        assertStatus(404, call(guest, GET, page, null));
        assertStatus(404, call(guest, GET, page + "/comments", null));
        assertEquals("私密版本", ok(call(editor, GET, manage, null)).path("bodyMarkdown").asText());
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
        assertEquals("PUBLISHED", dbStatus(id));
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
        assertPublished(ok(call(guest, GET, listing, null)).at("/items/0"), id, false);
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

    @Test void concurrentSubmissionsUseOneQuotaIncludingWithdrawnAndDeletedComments() {
        var reader = reader("频率测试读者");
        String path = draft("LIFE");
        ok(call(author.headers(), POST, path + "/publish", Map.of("version",0)));
        long withdrawn = ok(call(reader, POST, mine, Map.of("body","可撤回留言"))).path("id").asLong();
        ok(call(reader, DELETE, READER + "/comments/" + withdrawn, null));
        long deleted = ok(call(reader, POST, mine, Map.of("body","被删除留言"))).path("id").asLong();
        ok(call(author.headers(), DELETE, MANAGE + "/" + deleted, null));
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
        assertEquals(3, codes.stream().filter(status -> status == 200).count(), codes.toString());
        assertEquals(3, codes.stream().filter(status -> status == 429).count(), codes.toString());
        assertEquals(3, total(call(AdminHttpFixture.writeHeaders(), GET, listing, null)));
        assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM article_comment c JOIN article a ON a.id=c.article_id " +
                "WHERE a.slug=?", Integer.class, slug));
    }

    private void assertPublished(JsonNode item, long id, boolean own) {
        assertEquals(id, item.path("id").asLong(-1), item::toString);
        assertEquals("PUBLISHED", item.path("status").asText());
        assertTrue(item.path("mine").isBoolean(), item::toString);
        assertEquals(own, item.path("mine").booleanValue());
        assertFalse(item.has("email"));
        assertFalse(item.has("readerId"));
    }

    private void assertAbsentFromAllLists(HttpHeaders reader) {
        for (var response : List.of(call(AdminHttpFixture.writeHeaders(), GET, listing, null),
                call(reader, GET, listing, null), call(reader, GET, mine, null),
                call(author.headers(), GET, MANAGE, null))) {
            var data = ok(response);
            assertEquals(0, data.path("total").asLong(-1), data::toString);
            assertTrue(data.path("items").isArray() && data.path("items").isEmpty(), data::toString);
        }
    }

    private int deleteActivityCount(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM studio_activity WHERE owner_id=? " +
                "AND action='COMMENT_DELETE' AND resource_id=?", Integer.class, author.id(), id);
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
