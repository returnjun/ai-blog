package daoha.top.infrastructure.dao.po;

/** 来自同一 SQL 快照的文章阅读次数、在线人数、累计访客和全站浏览量。 */
public record ArticleMetricsPO(long viewCount, long articleOnline, long siteOnline, long siteVisitors, long siteViews,
                               long homeViews, long articleViews) {}
