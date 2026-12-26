package daoha.top.domain.analytics.service;

import daoha.top.domain.analytics.adapter.repository.IReadingMetricsRepository;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.types.exception.SiteException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 每个站点自然日，浏览器全站计一人次，首页和每篇文章分别计一次。 */
@Service
public class AnalyticsService {
    private static final int ONLINE_WINDOW_SECONDS = 90;
    private static final int CLEANUP_BATCH = 500;
    private static final Pattern VISITOR_DIGEST = Pattern.compile("[a-f0-9]{64}");
    private static final Pattern PUBLIC_PATH = Pattern.compile(
            "/(?:about|articles|projects|tools|tools/focus|decisions|albums(?:/[1-9][0-9]{0,18})?"
                    + "|(?:articles|projects|catalog/tools)/[a-z0-9]+(?:-[a-z0-9]+)*)?");
    private final IReadingMetricsRepository repository;

    public AnalyticsService(IReadingMetricsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticleMetrics read(String slug) {
        return metrics(publicArticle(slug, false));
    }

    public ArticleMetrics siteMetrics() {
        return repository.siteMetrics(ONLINE_WINDOW_SECONDS);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArticleMetrics visit(String slug, String visitorKey, UUID pageViewId, String pagePath) {
        // 旧版只在打开文章时发 visit，缺少页面标识的旧请求保留原有文章统计语义。
        if (pageViewId == null && slug == null) throw SiteException.invalid("请提供页面浏览标识");
        return record(slug, visitorKey, pageViewId, publicPath(slug, pagePath));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArticleMetrics heartbeat(String slug, String visitorKey) {
        return record(slug, visitorKey, null, null);
    }

    private ArticleMetrics record(String slug, String visitorKey, UUID pageViewId, String pagePath) {
        validateVisitor(visitorKey);
        Long articleId = slug == null ? null : publicArticle(slug, true);
        // 先锁定同一浏览器的在线行，避免多标签并发在日界两侧分别取得过期的判定时间。
        repository.markSitePresent(visitorKey);
        if (articleId != null) repository.markArticlePresent(articleId, visitorKey);
        // 心跳只保活。重试原请求即使跨过零点也不计为新访问。
        if (pagePath != null && (pageViewId == null || repository.registerVisit(pageViewId))) {
            var time = repository.visitTime();
            var dayStart = time.dayStartUtc();
            boolean visitor = repository.claimVisitor(visitorKey, time.utcNow(), dayStart);
            boolean home = "/".equals(pagePath) && repository.claimHomeView(visitorKey, time.utcNow(), dayStart);
            // 单篇阅读、全站文章阅读、总浏览共用一次判定，换网址也不重计。
            boolean article = articleId != null && repository.claimReading(articleId, visitorKey, time.utcNow(), dayStart);
            if (article) repository.incrementViews(articleId);
            if (visitor || home || article) repository.incrementSiteTotals(visitor, home, article);
        }
        return articleId == null ? siteMetrics() : metrics(articleId);
    }

    /** 每次提交一小批清理，让在线业务能在两批之间取得锁。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean purgeExpired() {
        return repository.purgeExpired(repository.visitTime().dayStartUtc(), ONLINE_WINDOW_SECONDS, CLEANUP_BATCH);
    }

    private static String publicPath(String slug, String supplied) {
        String articlePath = slug == null ? null : "/articles/" + slug;
        // 兼容早期仅上报文章标识或首页浏览编号的客户端。
        if (supplied == null) return articlePath == null ? "/" : articlePath;
        String path = supplied.length() > 1 && supplied.endsWith("/")
                ? supplied.substring(0, supplied.length() - 1) : supplied;
        if ("/index.html".equals(path)) path = "/";
        if ("/articles/about".equals(path)) path = "/about";
        if (supplied.startsWith("//") || path.length() > 175 || !PUBLIC_PATH.matcher(path).matches()
                || (articlePath != null && !articlePath.equals(path))) {
            throw SiteException.invalid("公开页面路径无效或与文章不匹配");
        }
        return path;
    }

    private ArticleMetrics metrics(long articleId) {
        return repository.metrics(articleId, ONLINE_WINDOW_SECONDS);
    }

    private long publicArticle(String slug, boolean lock) {
        if (!ContentSlug.isValid(slug, 160)) throw SiteException.invalid("文章网址标识格式无效");
        return repository.findPublicArticle(slug, lock)
                .orElseThrow(() -> SiteException.notFound("文章不存在"));
    }

    private void validateVisitor(String key) {
        if (key == null || !VISITOR_DIGEST.matcher(key).matches()) {
            throw SiteException.invalid("访客标识格式无效");
        }
    }
}
