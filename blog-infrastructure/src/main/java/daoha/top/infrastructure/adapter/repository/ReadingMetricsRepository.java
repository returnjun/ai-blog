package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.analytics.adapter.repository.IReadingMetricsRepository;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.infrastructure.dao.IReadingMetricsDao;
import daoha.top.infrastructure.dao.po.ArticleMetricsPO;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 去重凭证与累计量在领域服务开启的同一事务中提交。 */
@Repository
public class ReadingMetricsRepository implements IReadingMetricsRepository {
    private final IReadingMetricsDao dao;

    public ReadingMetricsRepository(IReadingMetricsDao dao) {
        this.dao = dao;
    }

    @Override
    public Optional<Long> findPublicArticle(String slug, boolean lockForActivity) {
        return Optional.ofNullable(dao.publicArticleId(slug, lockForActivity));
    }

    @Override
    public boolean claimReading(long articleId, String visitorKey, int windowMinutes) {
        return dao.claimWindow(articleId, visitorKey, windowMinutes) == 1;
    }

    @Override
    public void incrementViews(long articleId) {
        dao.incrementViews(articleId);
    }

    @Override
    public void markArticlePresent(long articleId, String visitorKey) {
        dao.markArticlePresent(articleId, visitorKey);
    }

    @Override
    public void markSitePresent(String visitorKey) {
        dao.markSitePresent(visitorKey);
        // 首次写入摘要的事务才增加总数。并发标签、重试和过期后回访均复用同一主键。
        if (dao.registerVisitor(visitorKey) == 1 && dao.incrementVisitors() != 1) {
            throw new IllegalStateException("全站访客统计尚未初始化");
        }
    }

    @Override
    public ArticleMetrics metrics(long articleId, int activeSeconds) {
        return snapshot(dao.metrics(articleId, activeSeconds));
    }

    @Override
    public ArticleMetrics siteMetrics(int activeSeconds) {
        return snapshot(dao.siteMetrics(activeSeconds));
    }

    private static ArticleMetrics snapshot(ArticleMetricsPO row) {
        return new ArticleMetrics(row.viewCount(), row.articleOnline(), row.siteOnline(), row.siteVisitors());
    }

    @Override
    public boolean purgeExpired(int windowMinutes, int activeSeconds, int batchSize) {
        int windows = dao.purgeReadWindows(windowMinutes, activeSeconds, batchSize);
        int presence = dao.purgePresence(activeSeconds, batchSize);
        return windows == batchSize || presence == batchSize;
    }
}
