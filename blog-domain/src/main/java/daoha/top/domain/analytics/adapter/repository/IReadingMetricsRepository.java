package daoha.top.domain.analytics.adapter.repository;

import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import java.util.Optional;

/** 阅读统计的数据边界。访客仅用浏览器匿名标识的摘要表示。 */
public interface IReadingMetricsRepository {
    Optional<Long> findPublicArticle(String slug, boolean lockForActivity);
    boolean claimReading(long articleId, String visitorKey, int windowMinutes);
    void incrementViews(long articleId);
    void markArticlePresent(long articleId, String visitorKey);
    void markSitePresent(String visitorKey);
    ArticleMetrics metrics(long articleId, int activeSeconds);
    ArticleMetrics siteMetrics(int activeSeconds);
    boolean purgeExpired(int windowMinutes, int activeSeconds, int batchSize);
}
