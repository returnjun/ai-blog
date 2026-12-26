package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ArticleMetricsPO;
import daoha.top.domain.analytics.model.valobj.VisitTime;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 管理文章累计量、短期阅读去重记录与访客心跳。 */
@Mapper
public interface IReadingMetricsDao {
    Long publicArticleId(@Param("slug") String slug, @Param("lock") boolean lock);
    void markArticlePresent(@Param("articleId") long articleId, @Param("visitorKey") String visitorKey);
    VisitTime visitTime();
    int claimWindow(@Param("articleId") long articleId, @Param("visitorKey") String visitorKey,
                    @Param("now") LocalDateTime now, @Param("dayStart") LocalDateTime dayStart);
    void incrementViews(@Param("articleId") long articleId);
    void markSitePresent(@Param("visitorKey") String visitorKey);
    int registerVisitor(@Param("visitorKey") String visitorKey);
    int claimVisitor(@Param("visitorKey") String visitorKey, @Param("now") LocalDateTime now,
                     @Param("dayStart") LocalDateTime dayStart);
    int registerPageView(@Param("pageViewId") String pageViewId);
    void lockHomeWindow(@Param("visitorKey") String visitorKey);
    int claimHomeWindow(@Param("visitorKey") String visitorKey, @Param("now") LocalDateTime now,
                        @Param("dayStart") LocalDateTime dayStart);
    int incrementSiteTotals(@Param("visitors") int visitors, @Param("home") int home, @Param("articles") int articles);
    ArticleMetricsPO metrics(@Param("articleId") long articleId, @Param("seconds") int seconds);
    ArticleMetricsPO siteMetrics(@Param("seconds") int seconds);
    int purgeReadWindows(@Param("dayStart") LocalDateTime dayStart, @Param("seconds") int seconds,
                         @Param("batchSize") int batchSize);
    int purgePresence(@Param("seconds") int seconds, @Param("batchSize") int batchSize);
    int purgePageViews(@Param("batchSize") int batchSize);
    int purgePageWindows(@Param("dayStart") LocalDateTime dayStart, @Param("batchSize") int batchSize);
    int purgeVisitors(@Param("dayStart") LocalDateTime dayStart, @Param("batchSize") int batchSize);
}
