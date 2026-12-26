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

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final Set<String> pageViews = new HashSet<>();
    private int priorVisitorDays;
    private int priorHomeDays;

    @BeforeEach void createAuthor() {
        author = AdminHttpFixture.create(admins, http);
    }

    @AfterEach void removeFixture() {
        if (author != null) {
            transactions.executeWithoutResult(tx -> {
                // 只冲销本账号和本测试浏览器带来的增量。跨日复用同一行，先前已计的日期单独保留。
                int visitorDays = priorVisitorDays;
                int homeDays = priorHomeDays;
                for (String visitor : visitors) {
                    homeDays += jdbc.update("DELETE FROM site_page_view_window WHERE visitor_key=UNHEX(SHA2(?,256))", visitor);
                    visitorDays += jdbc.update("DELETE FROM site_visitor WHERE visitor_key=UNHEX(SHA2(?,256))", visitor);
                    jdbc.update("DELETE FROM site_presence WHERE visitor_key=SHA2(?,256)", visitor);
                }
                for (String view : pageViews) {
                    jdbc.update("DELETE FROM site_page_view WHERE view_id=UNHEX(REPLACE(?,'-',''))", view);
                }
                long reads = jdbc.queryForObject("""
                        SELECT COALESCE(SUM(t.view_count),0) FROM article_read_total t
                        JOIN article a ON a.id=t.article_id WHERE a.owner_id=?
                        """, Long.class, author.id());
                jdbc.update("""
                        UPDATE site_visitor_total SET visitor_count=visitor_count-?, view_count=view_count-?,
                            home_view_count=home_view_count-?, article_view_count=article_view_count-? WHERE id=1
                        """, visitorDays, homeDays + reads, homeDays, reads);
                jdbc.update("DELETE FROM article WHERE owner_id=?", author.id());
            });
            author.close();
        }
    }

    @Test void onlyVisitsCountVisitorsEvenAfterPresenceCleanup() throws Exception {
        var before = totals();
        Article post = article();
        String first = visitor();
        String second = visitor();
        assertEquals(before, totals(stats(post)), "只读请求不能计入访客");

        concurrently(List.of(() -> siteHeartbeat(first), () -> siteHeartbeat(first),
                () -> visit(post, first), () -> heartbeat(post, second), () -> siteHeartbeat(second)));
        assertEquals(before.plus(1, 0, 1), totals());
        assertEquals(before.plus(1, 0, 1), totals(siteHeartbeat(first.toUpperCase(java.util.Locale.ROOT))));
        assertEquals(before.plus(2, 0, 2), totals(visit(post, second)));
        assertEquals(2, storedCount(post.id));

        jdbc.update("UPDATE site_presence SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 5 MINUTE WHERE visitor_key=SHA2(?,256)", first);
        analytics.purgeExpired();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM site_presence WHERE visitor_key=SHA2(?,256)", Integer.class, first));
        assertEquals(before.plus(2, 0, 2), totals(siteHeartbeat(visitor())));
        assertEquals(before.plus(2, 0, 2), totals(openPage(first, pageViewId(), "/articles")));
        assertEquals(before.plus(2, 0, 2), totals());
    }

    @Test void concurrentTabsRetriesLegacyRequestsAndRefreshShareTheHomeDay() throws Exception {
        var before = totals();
        var oneHome = before.plus(1, 1, 0);
        String browser = visitor();
        String first = pageViewId();
        String second = pageViewId();
        concurrently(List.of(() -> openPage(browser, first, "/"), () -> openPage(browser, second, "/index.html"),
                () -> openPage(browser, first.toUpperCase(java.util.Locale.ROOT), "/"), () -> openPage(browser, first, "/")));
        assertEquals(oneHome, totals());
        assertEquals(1, receipts(first));
        assertEquals(1, receipts(second));
        var legacy = ok(request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "pageViewId", pageViewId())));
        assertEquals(oneHome, totals(legacy), "无路径的旧请求与首页共用日界");
        String refresh = pageViewId();
        var heartbeat = ok(request(ANALYTICS + "/heartbeat", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "pageViewId", refresh)));
        assertEquals(oneHome, totals(heartbeat));
        assertEquals(0, receipts(refresh), "心跳不应占用浏览回执");
        var refreshed = openPage(browser, refresh, "/");
        assertEquals(oneHome, totals(refreshed));
        assertEquals(1, receipts(refresh));
        assertEquals(0, number(refreshed, "viewCount"));
        assertEquals(0, number(refreshed, "articleOnline"));
        String another = visitor();
        assertEquals(oneHome, totals(openPage(another, first, "/")), "回执按编号全站去重，重试也不增加访客");
        assertEquals(before.plus(2, 2, 0), totals(openPage(another, pageViewId(), "/")));
        assertEquals(before.plus(2, 2, 0), totals());
    }

    @Test void otherPublicPagesCountOneVisitorAndLeaveHomeAndArticleCountsUntouched() {
        var before = totals();
        String browser = visitor();
        Article page = article();
        jdbc.update("UPDATE article SET article_type='PAGE' WHERE id=?", page.id);
        for (String path : List.of("/articles", "/albums", "/albums/12", "/projects", "/tools", "/about",
                "/articles/" + page.slug, "/articles/", "/albums/12/", "/articles/about", "/decisions")) {
            assertEquals(before.plus(1, 0, 0), totals(openPage(browser, pageViewId(), path)), path);
        }
        assertEquals(0, storedCount(page.id));
        assertEquals(0, windows(browser));
        assertEquals(before.plus(1, 1, 0), totals(openPage(browser, pageViewId(), "/")));
        assertEquals(before.plus(1, 1, 0), totals());
    }

    @Test void siteMidnightSeparatesVisitDaysButHeartbeatsAndOldReceiptsCannotConsumeTheNewDay() throws Exception {
        var before = totals();
        String browser = visitor();
        Article post = article();
        String first = pageViewId();
        String read = pageViewId();
        var once = before.plus(1, 1, 1);
        openPage(browser, first, "/");
        assertEquals(once, totals(ok(articleVisit(post, browser, read))));
        var midnight = siteMidnightUtc();
        setCountedAt(browser, post, midnight);

        String suppressed = pageViewId();
        String suppressedRead = pageViewId();
        assertEquals(once, totals(openPage(browser, suppressed, "/")));
        assertEquals(once, totals(ok(articleVisit(post, browser, suppressedRead))));
        assertEquals(1, receipts(suppressed));
        assertEquals(1, receipts(suppressedRead));
        assertEquals(List.of(midnight, midnight, midnight), countedAt(browser, post), "刷新不得移动当天首次计数时间");

        // 模拟上一自然日最后一微秒的计数，保留原回执验证跨日重试。
        var previous = midnight.minusNanos(1000);
        setCountedAt(browser, post, previous);
        assertEquals(once, totals(siteHeartbeat(browser)));
        assertEquals(once, totals(heartbeat(post, browser)));
        for (String id : List.of(first, suppressed)) assertEquals(once, totals(openPage(browser, id, "/")));
        for (String id : List.of(read, suppressedRead)) assertEquals(once, totals(ok(articleVisit(post, browser, id))));
        assertEquals(1, storedCount(post.id));

        String home = pageViewId(), tab = pageViewId(), nextRead = pageViewId(), articleTab = pageViewId();
        concurrently(List.of(() -> openPage(browser, home, "/"), () -> openPage(browser, tab, "/"),
                () -> ok(articleVisit(post, browser, nextRead)), () -> ok(articleVisit(post, browser, articleTab))));
        priorVisitorDays++;
        priorHomeDays++;
        assertEquals(before.plus(2, 2, 2), totals());
        assertEquals(2, storedCount(post.id));
        assertEquals(1, windows(browser));
        assertTrue(countedAt(browser, post).stream().noneMatch(t -> t.isBefore(midnight)));
        assertEquals(before.plus(2, 2, 2), totals(visit(post, browser)));
    }

    @Test void eachArticleHasItsOwnDayAndLegacyVisitsUpdateTheSameTotals() {
        var before = totals();
        Article life = article();
        Article diary = article();
        jdbc.update("UPDATE article SET article_type='LIFE' WHERE id=?", life.id);
        jdbc.update("UPDATE article SET article_type='DIARY' WHERE id=?", diary.id);
        jdbc.update("INSERT INTO article_seo(article_id,no_index) VALUES (?,TRUE)", diary.id);
        String browser = visitor();
        var first = ok(articleVisit(life, browser, pageViewId()));
        assertEquals(before.plus(1, 0, 1), totals(first));
        assertEquals(1, number(first, "viewCount"));
        var refreshed = ok(request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "articleSlug", life.slug, "pageViewId", pageViewId())));
        assertEquals(before.plus(1, 0, 1), totals(refreshed), "旧版文章请求与文章路径共用日界");
        assertEquals(before.plus(1, 0, 1), totals(visit(life, browser)));
        assertEquals(before.plus(1, 0, 2), totals(visit(diary, browser)), "不收录的公开文章和旧版请求也计入阅读");
        assertEquals(before.plus(1, 0, 2), totals(ok(articleVisit(diary, browser, pageViewId()))));
        assertEquals(0, windows(browser), "阅读不占用首页计数");
        assertEquals(before.plus(1, 1, 2), totals(openPage(browser, pageViewId(), "/")));
        assertEquals(before.plus(2, 1, 3), totals(visit(life, visitor())));
        assertEquals(2, storedCount(life.id));
        assertEquals(1, storedCount(diary.id));
        assertEquals(before.plus(2, 1, 3), totals());
    }

    @Test void cleanupExpiresDaysAndReceiptsIndependentlyAndPreservesTotals() {
        var before = totals();
        String past = visitor(), today = visitor();
        String expired = pageViewId(), retained = pageViewId();
        Article post = article();
        openPage(past, expired, "/");
        openPage(today, retained, "/");
        visit(post, past);
        visit(post, today);
        var expected = before.plus(2, 2, 2);
        assertEquals(expected, totals());

        // 真实事务验证清理效果，回滚恢复本测试窗口，随后按浏览器和文章清理各自增量。
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var midnight = siteMidnightUtc();
            setCountedAt(past, post, midnight.minusNanos(1000));
            setCountedAt(today, post, midnight);
            assertEquals(1, jdbc.update("""
                    UPDATE site_page_view SET recorded_at=UTC_TIMESTAMP(6)-INTERVAL 25 HOUR
                    WHERE view_id=UNHEX(REPLACE(?,'-',''))
                    """, expired));
            assertEquals(1, jdbc.update("""
                    UPDATE site_page_view SET recorded_at=UTC_TIMESTAMP(6)-INTERVAL 23 HOUR
                    WHERE view_id=UNHEX(REPLACE(?,'-',''))
                    """, retained));
            analytics.purgeExpired();
            assertEquals(0, windows(past));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM site_visitor WHERE visitor_key=UNHEX(SHA2(?,256))",
                    Integer.class, past));
            assertEquals(1, windows(today));
            assertEquals(List.of(midnight, midnight, midnight), countedAt(today, post));
            assertEquals(0, receipts(expired));
            assertEquals(1, receipts(retained));
            assertEquals(2, storedCount(post.id));
            assertEquals(expected, storedTotals());
        });
        assertEquals(expected, totals());
    }

    private LocalDateTime siteMidnightUtc() {
        ZoneId zone = ZoneId.of(jdbc.queryForObject(
                "SELECT JSON_UNQUOTE(setting_value) FROM site_setting WHERE setting_key='site_timezone'", String.class));
        LocalDateTime utc = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDate()
                .atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private void setCountedAt(String browser, Article post, LocalDateTime value) {
        assertEquals(1, jdbc.update("UPDATE site_visitor SET last_counted_at=? WHERE visitor_key=UNHEX(SHA2(?,256))",
                value, browser));
        assertEquals(1, jdbc.update("""
                UPDATE site_page_view_window SET last_counted_at=?
                WHERE visitor_key=UNHEX(SHA2(?,256)) AND page_key=UNHEX(SHA2('/',256))
                """, value, browser));
        assertEquals(1, jdbc.update("""
                UPDATE article_read_window SET last_counted_at=? WHERE visitor_key=SHA2(?,256) AND article_id=?
                """, value, browser, post.id));
    }

    private List<LocalDateTime> countedAt(String browser, Article post) {
        return jdbc.queryForList("""
                SELECT last_counted_at FROM site_visitor WHERE visitor_key=UNHEX(SHA2(?,256))
                UNION ALL SELECT last_counted_at FROM site_page_view_window WHERE visitor_key=UNHEX(SHA2(?,256))
                UNION ALL SELECT last_counted_at FROM article_read_window WHERE visitor_key=SHA2(?,256) AND article_id=?
                """, LocalDateTime.class, browser, browser, browser, post.id);
    }

    private int windows(String browser) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM site_page_view_window WHERE visitor_key=UNHEX(SHA2(?,256))",
                Integer.class, browser);
    }

    private String pageViewId() {
        String id = UUID.randomUUID().toString();
        pageViews.add(id);
        return id;
    }

    private int receipts(String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM site_page_view WHERE view_id=UNHEX(REPLACE(?,'-',''))",
                Integer.class, id);
    }

    private record Totals(long visitors, long views, long home, long articles) {
        Totals plus(int people, int homeVisits, int reads) {
            return new Totals(visitors + people, views + homeVisits + reads, home + homeVisits, articles + reads);
        }
    }

    private Totals totals(JsonNode data) {
        return new Totals(number(data, "siteVisitors"), number(data, "siteViews"),
                number(data, "homeViews"), number(data, "articleViews"));
    }

    private Totals storedTotals() {
        return jdbc.queryForObject("""
                SELECT visitor_count, view_count, home_view_count, article_view_count
                FROM site_visitor_total WHERE id=1
                """, (rs, row) -> new Totals(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
    }

    private Totals totals() {
        var data = ok(request(ANALYTICS + "/site", HttpMethod.GET, new HttpHeaders(), null));
        var counts = totals(data);
        assertEquals(storedTotals(), counts);
        return counts;
    }

    private JsonNode openPage(String browser, String view, String path) {
        return ok(request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "pageViewId", view, "pagePath", path)));
    }

    private ResponseEntity<JsonNode> articleVisit(Article article, String browser, String view) {
        return request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "pageViewId", view, "articleSlug", article.slug, "pagePath", "/articles/" + article.slug));
    }

    @Test void duplicateVisitsAndParallelTabsShareOneArticleDay() throws Exception {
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

        assertEquals(totals(baseline).plus(2, 0, 3), totals());
        assertEquals(2, number(visit(first, alice), "viewCount"));
        assertEquals(2, storedCount(first.id));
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
        var before = totals();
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
        assertEquals(400, request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("pageViewId", pageViewId())).getStatusCode().value());
        for (String invalid : List.of("", "not-a-view", "00000000-0000-1000-8000-000000000000")) {
            assertEquals(400, request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                    Map.of("visitorId", visitor(), "pageViewId", invalid)).getStatusCode().value());
            assertEquals(400, articleVisit(article, visitor(), invalid).getStatusCode().value());
        }
        assertEquals(0, number(stats(article), "articleOnline"));
        assertEquals(0, storedCount(article.id));
        assertEquals(before, totals());
    }

    @Test void invalidPathsAndMismatchedArticlePathsCannotClaimReceiptsOrWindows() {
        var before = totals();
        String browser = visitor();
        Article article = article();
        for (String path : List.of("", "//", "https://other.example/", "/admin/", "/reader", "/articles?q=1", "/about#intro")) {
            String view = pageViewId();
            var result = request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                    Map.of("visitorId", browser, "pageViewId", view, "pagePath", path));
            assertEquals(400, result.getStatusCode().value(), path);
            assertEquals(0, receipts(view));
        }
        String view = pageViewId();
        var mismatched = request(ANALYTICS + "/visit", HttpMethod.POST, AdminHttpFixture.writeHeaders(),
                Map.of("visitorId", browser, "pageViewId", view, "articleSlug", article.slug, "pagePath", "/articles"));
        assertEquals(400, mismatched.getStatusCode().value());
        assertEquals(0, receipts(view));
        assertEquals(0, windows(browser));
        assertEquals(0, storedCount(article.id));
        assertEquals(before, totals());
    }

    @Test void cleanupRemovesExpiredPresenceButKeepsTotalsAndUnexpiredReadWindows() {
        Article article = article();
        String expired = visitor();
        String retained = visitor();
        String homepageOnly = visitor();
        visit(article, expired);
        visit(article, retained);
        siteHeartbeat(homepageOnly);
        var midnight = siteMidnightUtc();
        jdbc.update("""
                UPDATE article_read_window SET last_seen_at=UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,
                    last_counted_at=IF(visitor_key=SHA2(?,256),?,?)
                WHERE article_id=?
                """, expired, midnight.minusNanos(1000), midnight, article.id);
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
        var before = totals();
        String view = pageViewId();
        for (var response : List.of(
                request(ANALYTICS + "/articles/" + article.slug, HttpMethod.GET, new HttpHeaders(), null),
                track("/visit", article, visitor), articleVisit(article, visitor, view),
                track("/heartbeat", article, visitor))) {
            assertEquals(404, response.getStatusCode().value(), () -> String.valueOf(response.getBody()));
            assertNotNull(response.getBody());
            assertEquals("0404", response.getBody().path("code").textValue());
            assertFalse(response.getBody().hasNonNull("data"));
        }
        assertEquals(0, receipts(view));
        assertEquals(before, totals());
    }

    @Test void articleAccessAndStableArticleIdApplyToEveryMetricsEndpoint() {
        var before = totals();
        var article = article();
        var browser = visitor();
        assertEquals(1, number(ok(articleVisit(article, browser, pageViewId())), "viewCount"));
        var renamed = new Article(article.id, article.slug + "-renamed");
        jdbc.update("UPDATE article SET slug=? WHERE id=?", renamed.slug, article.id);
        unavailable(article, browser);
        assertEquals(1, number(ok(articleVisit(renamed, browser, pageViewId())), "viewCount"));
        assertEquals(before.plus(1, 0, 1), totals(), "修改网址仍沿用文章编号和当天计数");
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
