package daoha.top.trigger.http;

import daoha.top.api.IReadingMetricsService;
import daoha.top.api.dto.ReadingMetricsDTO.Activity;
import daoha.top.api.dto.ReadingMetricsDTO.ArticleStats;
import daoha.top.api.dto.ReadingMetricsDTO.SiteStats;
import daoha.top.api.response.Response;
import daoha.top.domain.analytics.model.valobj.ArticleMetrics;
import daoha.top.domain.analytics.service.AnalyticsService;
import daoha.top.types.exception.SiteException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.*;

/** 通过随机浏览器标识和公开页面路径统计访问，无需账户或 IP。 */
@RestController
@RequestMapping("/api/v1/analytics")
public class ReadingMetricsController implements IReadingMetricsService {
    private static final Pattern UUID_V4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);
    private final AnalyticsService analytics;

    public ReadingMetricsController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    @Override @GetMapping("/site")
    public Response<SiteStats> site() {
        var metrics = analytics.siteMetrics();
        return new Response<>("0000", "成功", new SiteStats(metrics.siteOnline(), metrics.siteVisitors(),
                metrics.siteViews(), metrics.homeViews(), metrics.articleViews()));
    }

    @Override @GetMapping("/articles/{slug}")
    public Response<ArticleStats> article(@PathVariable("slug") String slug) {
        return snapshot(analytics.read(slug));
    }

    @Override @PostMapping("/visit")
    public Response<ArticleStats> visit(@RequestBody Activity input) {
        String view = input.pageViewId();
        if (view != null && !UUID_V4.matcher(view).matches()) throw SiteException.invalid("页面浏览标识格式无效");
        return snapshot(analytics.visit(input.articleSlug(), digest(input.visitorId()),
                view == null ? null : UUID.fromString(view), input.pagePath()));
    }

    @Override @PostMapping("/heartbeat")
    public Response<ArticleStats> heartbeat(@RequestBody Activity input) {
        return snapshot(analytics.heartbeat(input.articleSlug(), digest(input.visitorId())));
    }

    private static Response<ArticleStats> snapshot(ArticleMetrics metrics) {
        return new Response<>("0000", "成功", new ArticleStats(metrics.viewCount(), metrics.articleOnline(),
                metrics.siteOnline(), metrics.siteVisitors(), metrics.siteViews(), metrics.homeViews(), metrics.articleViews()));
    }

    private static String digest(String id) {
        if (id == null || !UUID_V4.matcher(id).matches()) throw SiteException.invalid("请使用有效的随机浏览器标识");
        try {
            byte[] bytes = id.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
