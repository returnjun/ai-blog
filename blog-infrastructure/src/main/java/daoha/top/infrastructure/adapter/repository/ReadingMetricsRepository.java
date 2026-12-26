package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.analytics.adapter.repository.IReadingMetricsRepository;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.domain.analytics.model.valobj.VisitTime;
import java.time.LocalDateTime;
import daoha.top.infrastructure.dao.IReadingMetricsDao;
import daoha.top.infrastructure.dao.po.ArticleMetricsPO;
import java.util.Optional;
import java.util.UUID;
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
    public VisitTime visitTime() {
        return dao.visitTime();
    }

    @Override
    public boolean claimReading(long articleId, String visitorKey, LocalDateTime now, LocalDateTime dayStart) {
        return dao.claimWindow(articleId, visitorKey, now, dayStart) == 1;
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
    public boolean registerVisit(UUID pageViewId) {
        return dao.registerPageView(pageViewId.toString()) == 1;
    }

    @Override
    public boolean claimHomeView(String visitorKey, LocalDateTime now, LocalDateTime dayStart) {
        dao.lockHomeWindow(visitorKey);
        return dao.claimHomeWindow(visitorKey, now, dayStart) == 1;
    }

    @Override
    public void markSitePresent(String visitorKey) {
        dao.markSitePresent(visitorKey);
    }

    @Override
    public boolean claimVisitor(String visitorKey, LocalDateTime now, LocalDateTime dayStart) {
        dao.registerVisitor(visitorKey);
        return dao.claimVisitor(visitorKey, now, dayStart) == 1;
    }

    @Override
    public void incrementSiteTotals(boolean visitor, boolean homeView, boolean articleView) {
        if (dao.incrementSiteTotals(visitor ? 1 : 0, homeView ? 1 : 0, articleView ? 1 : 0) != 1) {
            throw new IllegalStateException("全站统计尚未初始化");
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
        return new ArticleMetrics(row.viewCount(), row.articleOnline(), row.siteOnline(), row.siteVisitors(),
                row.siteViews(), row.homeViews(), row.articleViews());
    }

    @Override
    public boolean purgeExpired(LocalDateTime dayStart, int activeSeconds, int batchSize) {
        // 与 visit 按相同顺序取得各表的锁。
        int presence = dao.purgePresence(activeSeconds, batchSize);
        int windows = dao.purgeReadWindows(dayStart, activeSeconds, batchSize);
        int views = dao.purgePageViews(batchSize);
        int visitors = dao.purgeVisitors(dayStart, batchSize);
        int pageWindows = dao.purgePageWindows(dayStart, batchSize);
        return windows == batchSize || presence == batchSize || views == batchSize
                || pageWindows == batchSize || visitors == batchSize;
    }
}
