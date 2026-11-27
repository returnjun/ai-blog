package daoha.top.api;

import daoha.top.api.dto.ReadingMetricsDTO.*;
import daoha.top.api.response.Response;

/** 公开网站的阅读统计。读取快照、实际进入和持续在线使用不同的操作。 */
public interface IReadingMetricsService {
    Response<SiteOnline> site();
    Response<ArticleStats> article(String slug);
    Response<ArticleStats> visit(Activity input);
    Response<ArticleStats> heartbeat(Activity input);
}
