package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ArticleMetricsPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 管理文章累计量、短期阅读去重记录与访客心跳。 */
@Mapper
public interface IReadingMetricsDao {
    Long publicArticleId(@Param("slug") String slug, @Param("lock") boolean lock);
    void markArticlePresent(@Param("articleId") long articleId, @Param("visitorKey") String visitorKey);
    int claimWindow(@Param("articleId") long articleId, @Param("visitorKey") String visitorKey,
                    @Param("minutes") int minutes);
    void incrementViews(@Param("articleId") long articleId);
    void markSitePresent(@Param("visitorKey") String visitorKey);
    int registerVisitor(@Param("visitorKey") String visitorKey);
    int incrementVisitors();
    ArticleMetricsPO metrics(@Param("articleId") long articleId, @Param("seconds") int seconds);
    ArticleMetricsPO siteMetrics(@Param("seconds") int seconds);
    int purgeReadWindows(@Param("minutes") int minutes, @Param("seconds") int seconds,
                         @Param("batchSize") int batchSize);
    int purgePresence(@Param("seconds") int seconds, @Param("batchSize") int batchSize);
}
