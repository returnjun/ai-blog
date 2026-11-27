package daoha.top.infrastructure.dao.po;

/** 来自同一 SQL 快照的累计阅读量、本文与全站在线数。 */
public record ArticleMetricsPO(long viewCount, long articleOnline, long siteOnline) {}
