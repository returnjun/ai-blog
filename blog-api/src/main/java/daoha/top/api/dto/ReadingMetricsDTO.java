package daoha.top.api.dto;

/** 匿名读者统计契约。访客标识由同一浏览器的前台标签页共享。 */
public final class ReadingMetricsDTO {
    private ReadingMetricsDTO() {}
    public record Activity(String visitorId, String articleSlug, String pageViewId, String pagePath) {}
    public record ArticleStats(long viewCount, long articleOnline, long siteOnline, long siteVisitors, long siteViews,
                               long homeViews, long articleViews) {}
    public record SiteStats(long siteOnline, long siteVisitors, long siteViews, long homeViews, long articleViews) {}
}
