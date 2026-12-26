package daoha.top.domain.analytics.adapter.repository;

import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.domain.analytics.model.valobj.VisitTime;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/** 阅读统计的数据边界。访客仅用浏览器匿名标识的摘要表示。 */
public interface IReadingMetricsRepository {
    Optional<Long> findPublicArticle(String slug, boolean lockForActivity);
    VisitTime visitTime();
    boolean claimReading(long articleId, String visitorKey, LocalDateTime now, LocalDateTime dayStart);
    void incrementViews(long articleId);
    void markArticlePresent(long articleId, String visitorKey);
    boolean registerVisit(UUID pageViewId);
    boolean claimHomeView(String visitorKey, LocalDateTime now, LocalDateTime dayStart);
    boolean claimVisitor(String visitorKey, LocalDateTime now, LocalDateTime dayStart);
    void markSitePresent(String visitorKey);
    void incrementSiteTotals(boolean visitor, boolean homeView, boolean articleView);
    ArticleMetrics metrics(long articleId, int activeSeconds);
    ArticleMetrics siteMetrics(int activeSeconds);
    boolean purgeExpired(LocalDateTime dayStart, int activeSeconds, int batchSize);
}
