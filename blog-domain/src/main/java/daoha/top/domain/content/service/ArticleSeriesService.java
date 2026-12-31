package daoha.top.domain.content.service;

import daoha.top.domain.content.adapter.repository.IArticleSeriesRepository;
import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class ArticleSeriesService {
    private final IArticleSeriesRepository series;

    public ArticleSeriesService(IArticleSeriesRepository series) {
        this.series = series;
    }

    public ArticleSeries create(long owner, String name) {
        return series.create(owner, ArticleSeries.normalizeName(name));
    }

    public List<ArticleSeries> owned(long owner) {
        return series.owned(owner);
    }

    public List<ArticleSeries.Published> published() {
        return series.published();
    }

    @Transactional(readOnly = true)
    public ArticleSeries.Detail detail(long owner, long id) {
        return series.detail(owner, id, false).orElseThrow(() -> SiteException.notFound("专栏不存在"));
    }

    // 写操作先锁住专栏，再核对当前版本和成员，直至整个操作提交。
    private ArticleSeries.Detail locked(long owner, long id, String version) {
        var current = series.detail(owner, id, true).orElseThrow(() -> SiteException.notFound("专栏不存在"));
        current.requireVersion(version);
        return current;
    }

    @Transactional
    public ArticleSeries.Detail rename(long owner, long id, String version, String name) {
        var current = locked(owner, id, version);
        String normalized = ArticleSeries.normalizeName(name);
        if (normalized.equals(current.name())) return current;
        series.rename(owner, id, normalized);
        return detail(owner, id);
    }

    @Transactional
    public ArticleSeries.Detail reorder(long owner, long id, String version, List<Long> order) {
        var current = locked(owner, id, version);
        current.requirePermutation(order);
        series.reorder(owner, id, order);
        return detail(owner, id);
    }

    @Transactional
    public void delete(long owner, long id, String version) {
        locked(owner, id, version);
        series.deleteAndDetach(owner, id);
    }

    /** 历史快照保持原样。恢复正文时已删除的专栏视为无归属，不能按重名专栏重新绑定。 */
    public ArticleContent restorable(long owner, ArticleContent content) {
        return content.seriesId() == null || series.owns(owner, content.seriesId())
                ? content : content.withoutSeries();
    }
}
