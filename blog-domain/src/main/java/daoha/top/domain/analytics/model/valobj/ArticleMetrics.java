package daoha.top.domain.analytics.model.valobj;

/** 全站统计和可选的文章统计。仅统计全站时，前两项为零。 */
public record ArticleMetrics(long viewCount, long articleOnline, long siteOnline, long siteVisitors, long siteViews,
                             long homeViews, long articleViews) {}
