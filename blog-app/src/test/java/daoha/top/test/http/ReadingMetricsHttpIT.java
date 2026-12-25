package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.domain.analytics.service.AnalyticsService;
import daoha.top.infrastructure.dao.IAdminUserDao;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 HTTP 会话和 MySQL 存储联合验证去重、在线有效期与文章可见性。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReadingMetricsHttpIT {
    private static final String ARTICLES = "/api/v1/articles/";
    private static final String ANALYTICS = "/api/v1/analytics";
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IAdminUserDao admins;
    @Autowired private AnalyticsService analytics;
    @Autowired private TransactionTemplate transactions;
    private AdminHttpFixture author;
    private final List<String> visitors = new ArrayList<>();

    @BeforeEach void createAuthor() {
        author = AdminHttpFixture.create(admins, http);
    }

    @AfterEach void removeFixture() {
        if (author != null) {
            transactions.executeWithoutResult(tx -> {
                int removed = 0;
                for (String visitor : visitors) {
                    jdbc.update("DELETE FROM site_presence WHERE visitor_key=SHA2(?,256)", visitor);
                    removed += jdbc.update("DELETE FROM site_visitor WHERE visitor_key=UNHEX(SHA2(?,256))", visitor);
                }
                jdbc.update("UPDATE site_visitor_total SET visitor_count=visitor_count-? WHERE id=1", removed);
            });
            jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
            author.close();
        }
    }

    @Test void uniqueVisitorsSurviveConcurrentTabsPageChangesAndPresenceCleanup() throws Exception {
        long before = visitorCount();
        Article post = article();
        String first = visitor();
        String second = visitor();
        assertEquals(before, number(stats(post), "siteVisitors"));
        assertEquals(before, visitorCount(), "只读请求不能计入访客");

        concurrently(List.of(() -> siteHeartbeat(first), () -> siteHeartbeat(first),
                () -> visit(post, first), () -> heartbeat(post, second), () -> siteHeartbeat(second)));
        assertEquals(before + 2, visitorCount());
        assertEquals(before + 2, number(siteHeartbeat(first.toUpperCase(java.util.Locale.ROOT)), "siteVisitors"));
        assertEquals(before + 2, number(visit(post, second), "siteVisitors"));
        assertEquals(2, storedCount(post.id));

        jdbc.update("UPDATE site_presence SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 5 MINUTE WHERE visitor_key=SHA2(?,256)", first);
        analytics.purgeExpired();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM site_presence WHERE visitor_key=SHA2(?,256)", Integer.class, first));
        assertEquals(before + 2, visitorCount());
        assertEquals(before + 2, number(siteHeartbeat(first), "siteVisitors"));
        assertEquals(before + 3, number(siteHeartbeat(visitor()), "siteVisitors"));
        assertEquals(before + 3, visitorCount());
    }

    private long visitorCount() {
        var result = ok(request(ANALYTICS + "/site", HttpMethod.GET, new HttpHeaders(), null));
        long total = number(result, "siteVisitors");
        assertEquals(total, jdbc.queryForObject("SELECT COUNT(*) FROM site_visitor", Long.class));
        return total;
    }

    @Test void duplicateVisitsAndParallelTabsShareOneThirtyMinuteWindow() throws Exception {
        Article first = article();
        Article second = article();
        var baseline = stats(first);
        assertEquals(0, number(baseline, "viewCount"));
        long initialOnline = number(baseline, "siteOnline");
        var alice = visitor();
        var bob = visitor();

        // 详情、列表、写作台预览和只读统计可以被爬虫/预加载请求读取。
        ok(request(ARTICLES + first.slug, HttpMethod.GET, new HttpHeaders(), null));
        ok(request("/api/v1/articles", HttpMethod.GET, new HttpHeaders(), null));
        ok(request("/api/v1/admin/articles/" + first.id, HttpMethod.GET, author.headers(), null));
        assertEquals(0, storedCount(first.id));
        assertEquals(0, number(stats(first), "articleOnline"));

        concurrently(List.of(() -> visit(first, alice), () -> visit(first, bob),
                () -> visit(first, alice), () -> visit(first, bob), () -> visit(first, alice)));
        assertEquals(2, storedCount(first.id));
        assertEquals(2, number(stats(first), "articleOnline"));
        assertEquals(initialOnline + 2, number(stats(first), "siteOnline"));
        assertEquals(1, number(visit(second, alice), "viewCount"));
        assertEquals(initialOnline + 2, number(stats(second), "siteOnline"));
        assertEquals(1, number(stats(second), "articleOnline"));

        // 仅移动本测试文章的时间，直接验证重复打开不会把去重期限向后续。
        jdbc.update("UPDATE article_read_window SET last_counted_at=UTC_TIMESTAMP(6)-INTERVAL 29 MINUTE WHERE article_id=?", first.id);
        var before = jdbc.queryForList("SELECT last_counted_at FROM article_read_window WHERE article_id=? ORDER BY visitor_key", first.id);
        assertEquals(2, number(visit(first, alice), "viewCount"));
        assertEquals(before, jdbc.queryForList("SELECT last_counted_at FROM article_read_window WHERE article_id=? ORDER BY visitor_key", first.id));
        jdbc.update("UPDATE article_read_window SET last_counted_at=UTC_TIMESTAMP(6)-INTERVAL 31 MINUTE WHERE article_id=?", first.id);
        assertEquals(2, number(heartbeat(first, alice), "viewCount"));
        assertEquals(3, number(visit(first, alice), "viewCount"));
        assertEquals(3, storedCount(first.id));
        assertEquals(0, jdbc.queryForObject("SELECT version FROM article WHERE id=?", Integer.class, first.id));
    }

    @Test void presenceExpiresIndependentlyOfPersistentReadCounts() {
        var article = article();
        var browser = visitor();
        long baseline = number(stats(article), "siteOnline");
        assertEquals(0, number(heartbeat(article, browser), "viewCount"));
        assertEquals(1, number(stats(article), "articleOnline"));
        assertEquals(baseline + 1, number(stats(article), "siteOnline"));
        assertEquals(1, number(visit(article, browser), "viewCount"));
        jdbc.update("UPDATE article_read_window SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 91 SECOND WHERE article_id=?", article.id);
        jdbc.update("""
                UPDATE site_presence s JOIN article_read_window w ON w.visitor_key=s.visitor_key
                SET s.last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 91 SECOND WHERE w.article_id=?
                """, article.id);
        var offline = stats(article);
        assertEquals(0, number(offline, "articleOnline"));
        assertEquals(baseline, number(offline, "siteOnline"));
        assertEquals(1, number(offline, "viewCount"));
        siteHeartbeat(browser);
        var onAnotherPage = stats(article);
        assertEquals(baseline + 1, number(onAnotherPage, "siteOnline"));
        var home = ok(request(ANALYTICS + "/site", HttpMethod.GET, new HttpHeaders(), null));
        assertEquals(baseline + 1, number(home, "siteOnline"));
        assertEquals(0, number(onAnotherPage, "articleOnline"));
        assertEquals(1, number(heartbeat(article, browser), "articleOnline"));
        assertEquals(1, storedCount(article.id));
    }

    @Test void anonymousWritesNeedAValidVisitorAndSameOrigin() {
        long before = visitorCount();
        var article = article();
        var payload = Map.of("visitorId", visitor(), "articleSlug", article.slug);
        for (String action : List.of("/visit", "/heartbeat")) {
            var missingHeader = new HttpHeaders();
            missingHeader.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
            assertEquals(403, request(ANALYTICS + action, HttpMethod.POST, missingHeader, payload).getStatusCode().value());
            var foreign = AdminHttpFixture.writeHeaders();
            foreign.setOrigin("https://other.example");
            assertEquals(403, request(ANALYTICS + action, HttpMethod.POST, foreign, payload).getStatusCode().value());
            var invalid = Map.of("visitorId", "arbitrary-value", "articleSlug", article.slug);
            assertEquals(400, request(ANALYTICS + action, HttpMethod.POST, AdminHttpFixture.writeHeaders(), invalid).getStatusCode().value());
        }
        assertEquals(400, request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", visitor())).getStatusCode().value());
        assertEquals(0, number(stats(article), "articleOnline"));
        assertEquals(0, storedCount(article.id));
        assertEquals(before, visitorCount());
    }

    @Test void cleanupRemovesExpiredPresenceButKeepsTotalsAndUnexpiredReadWindows() {
        Article article = article();
        String expired = visitor();
        String retained = visitor();
        String homepageOnly = visitor();
        visit(article, expired);
        visit(article, retained);
        siteHeartbeat(homepageOnly);
        jdbc.update("""
                UPDATE article_read_window SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,
                    last_counted_at=IF(visitor_key=SHA2(?,256),UTC_TIMESTAMP(6)-INTERVAL 31 MINUTE,
                                                               UTC_TIMESTAMP(6)-INTERVAL 10 MINUTE)
                WHERE article_id=?
                """, expired, article.id);
        assertEquals(3, jdbc.update("""
                UPDATE site_presence SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE
                WHERE visitor_key IN (SHA2(?,256),SHA2(?,256),SHA2(?,256))
                """, expired, retained, homepageOnly));

        analytics.purgeExpired();

        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM site_presence WHERE visitor_key IN (SHA2(?,256),SHA2(?,256),SHA2(?,256))
                """, Integer.class, expired, retained, homepageOnly));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article_read_window WHERE article_id=?",
                Integer.class, article.id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM article_read_window WHERE article_id=? AND visitor_key=SHA2(?,256)",
                Integer.class, article.id, retained));
        assertEquals(2, storedCount(article.id));
        assertEquals(2, number(visit(article, retained), "viewCount"));
        assertEquals(3, number(visit(article, expired), "viewCount"));
    }

    private String visitor() {
        String uuid = UUID.randomUUID().toString();
        visitors.add(uuid);
        return uuid;
    }

    private JsonNode stats(Article article) {
        return ok(request(ANALYTICS + "/articles/" + article.slug, HttpMethod.GET, new HttpHeaders(), null));
    }

    private JsonNode visit(Article article, String visitor) {
        return ok(track("/visit", article, visitor));
    }

    private JsonNode heartbeat(Article article, String visitor) {
        return ok(track("/heartbeat", article, visitor));
    }

    private JsonNode siteHeartbeat(String visitor) {
        var data = ok(request(ANALYTICS + "/heartbeat", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", visitor)));
        assertEquals(0, number(data, "viewCount"));
        assertEquals(0, number(data, "articleOnline"));
        return data;
    }

    private ResponseEntity<JsonNode> track(String path, Article article, String visitor) {
        return request(ANALYTICS + path, HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", visitor, "articleSlug", article.slug));
    }

    private void unavailable(Article article, String visitor) {
        for (var response : List.of(
                request(ANALYTICS + "/articles/" + article.slug, HttpMethod.GET, new HttpHeaders(), null),
                track("/visit", article, visitor), track("/heartbeat", article, visitor))) {
            assertEquals(404, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
            assertNotNull(response.getBody());
            assertEquals("0404", response.getBody().path("code").textValue());
            assertFalse(response.getBody().hasNonNull("data"));
        }
    }

    @Test void articleAccessAndStableArticleIdApplyToEveryMetricsEndpoint() {
        var article = article();
        var browser = visitor();
        assertEquals(1, number(visit(article, browser), "viewCount"));
        var renamed = new Article(article.id, article.slug + "-renamed");
        jdbc.update("UPDATE article SET slug=? WHERE id=?", renamed.slug, article.id);
        unavailable(article, browser);
        assertEquals(1, number(visit(renamed, browser), "viewCount"));
        jdbc.update("UPDATE article SET visibility='PRIVATE' WHERE id=?", article.id);
        unavailable(renamed, browser);
        jdbc.update("UPDATE article SET visibility='PUBLIC', status='OFFLINE' WHERE id=?", article.id);
        unavailable(renamed, browser);
        jdbc.update("UPDATE article SET status='DRAFT' WHERE id=?", article.id);
        unavailable(renamed, browser);
        jdbc.update("UPDATE article SET status='PUBLISHED',deleted_at=UTC_TIMESTAMP(6) WHERE id=?", article.id);
        unavailable(renamed, browser);
        jdbc.update("UPDATE article SET deleted_at=NULL,article_type='PAGE' WHERE id=?", article.id);
        unavailable(renamed, browser);
        assertEquals(1, storedCount(article.id));
    }

    private Article article() {
        String slug = "metrics-it-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO article(owner_id,slug,title,body_markdown,article_type,status,visibility,published_at)
                VALUES (?,?,'阅读统计测试','正文','TECH','PUBLISHED','PUBLIC',UTC_TIMESTAMP(6))
                """, author.id(), slug);
        long id = jdbc.queryForObject("SELECT id FROM article WHERE owner_id=? AND slug=?", Long.class, author.id(), slug);
        return new Article(id, slug);
    }

    private ResponseEntity<JsonNode> request(String path, HttpMethod method, HttpHeaders headers, Object body) {
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private JsonNode ok(ResponseEntity<JsonNode> response) {
        assertEquals(200, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
        assertNotNull(response.getBody());
        assertEquals("0000", response.getBody().path("code").asText());
        return response.getBody().path("data");
    }

    private long number(JsonNode data, String field) {
        assertTrue(data.path(field).isIntegralNumber(), () -> field + " missing from " + data);
        return data.path(field).longValue();
    }

    private long storedCount(long articleId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(view_count),0) FROM article_read_total WHERE article_id=?",
                Long.class, articleId);
    }

    /** 同时发起独立 HTTP 请求，避免串行测试漏过首次进入时的竞态。 */
    private void concurrently(List<Callable<JsonNode>> calls) throws Exception {
        var executor = Executors.newFixedThreadPool(calls.size());
        var ready = new CountDownLatch(calls.size());
        var start = new CountDownLatch(1);
        try {
            List<Future<JsonNode>> requests = new ArrayList<>();
            for (var call : calls) {
                requests.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new AssertionError("并发测试未启动");
                    return call.call();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (var response : requests) assertNotNull(response.get(20, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private record Article(long id, String slug) {}
}
