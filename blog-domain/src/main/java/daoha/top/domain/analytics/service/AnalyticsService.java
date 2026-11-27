package daoha.top.domain.analytics.service;

import daoha.top.domain.analytics.adapter.repository.IReadingMetricsRepository;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.types.exception.SiteException;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 同一浏览器对同一文章每半小时可计一次阅读；心跳只更新在线状态。 */
@Service
public class AnalyticsService {
    private static final int READING_WINDOW_MINUTES = 30;
    private static final int ONLINE_WINDOW_SECONDS = 90;
    private static final int CLEANUP_BATCH = 500;
    private static final Pattern VISITOR_DIGEST = Pattern.compile("[a-f0-9]{64}");
    private final IReadingMetricsRepository repository;

    public AnalyticsService(IReadingMetricsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ArticleMetrics read(String slug) {
        return metrics(publicArticle(slug, false));
    }

    public long siteOnline() {
        return repository.countSiteOnline(ONLINE_WINDOW_SECONDS);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArticleMetrics visit(String slug, String visitorKey) {
        validateVisitor(visitorKey);
        long articleId = publicArticle(slug, true);
        // 先标记本文在线并取得这对“文章、访客”的行锁，重试也不会重复获得阅读资格。
        repository.markArticlePresent(articleId, visitorKey);
        if (repository.claimReading(articleId, visitorKey, READING_WINDOW_MINUTES)) {
            repository.incrementViews(articleId);
        }
        repository.markSitePresent(visitorKey);
        return metrics(articleId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ArticleMetrics heartbeat(String slug, String visitorKey) {
        validateVisitor(visitorKey);
        if (slug == null) {
            repository.markSitePresent(visitorKey);
            return new ArticleMetrics(0, 0, siteOnline());
        }
        long articleId = publicArticle(slug, true);
        repository.markArticlePresent(articleId, visitorKey);
        repository.markSitePresent(visitorKey);
        return metrics(articleId);
    }

    /** 每次提交一小批清理，让在线业务能在两批之间取得锁。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean purgeExpired() {
        return repository.purgeExpired(READING_WINDOW_MINUTES, ONLINE_WINDOW_SECONDS, CLEANUP_BATCH);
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
