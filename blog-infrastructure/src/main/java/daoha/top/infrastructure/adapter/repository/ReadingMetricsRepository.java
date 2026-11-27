package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.analytics.adapter.repository.IReadingMetricsRepository;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.infrastructure.dao.IReadingMetricsDao;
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
    }

    @Override
    public ArticleMetrics metrics(long articleId, int activeSeconds) {
        var row = dao.metrics(articleId, activeSeconds);
        return new ArticleMetrics(row.viewCount(), row.articleOnline(), row.siteOnline());
    }

    @Override
    public long countSiteOnline(int activeSeconds) {
        return dao.countSiteOnline(activeSeconds);
    }

    @Override
    public boolean purgeExpired(int windowMinutes, int activeSeconds, int batchSize) {
        int windows = dao.purgeReadWindows(windowMinutes, activeSeconds, batchSize);
        int presence = dao.purgePresence(activeSeconds, batchSize);
        return windows == batchSize || presence == batchSize;
    }
}
