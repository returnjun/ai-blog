package daoha.top.domain.analytics.model.valobj;

/** 一篇文章的累计阅读量、该文章以及全站当前活跃的独立浏览器数。 */
public record ArticleMetrics(long viewCount, long articleOnline, long siteOnline) {}
