package daoha.top.infrastructure.dao.po;

/** 来自同一 SQL 快照的阅读次数、在线人数和累计访客数。 */
public record ArticleMetricsPO(long viewCount, long articleOnline, long siteOnline, long siteVisitors) {}
