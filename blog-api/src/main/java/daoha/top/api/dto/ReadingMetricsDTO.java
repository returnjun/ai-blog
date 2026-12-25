package daoha.top.api.dto;

/** 匿名读者统计契约。访客标识由同一浏览器的前台标签页共享。 */
public final class ReadingMetricsDTO {
    private ReadingMetricsDTO() {}
    public record Activity(String visitorId, String articleSlug) {}
    public record ArticleStats(long viewCount, long articleOnline, long siteOnline, long siteVisitors) {}
    public record SiteStats(long siteOnline, long siteVisitors) {}
}
