package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.content.adapter.repository.IArticleSeriesRepository;
import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.infrastructure.dao.IArticleDao;
import daoha.top.infrastructure.dao.po.ArticleSeriesPO;
import daoha.top.types.exception.SiteException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
public class ArticleSeriesRepository implements IArticleSeriesRepository {
    private final IArticleDao articleDao;

    public ArticleSeriesRepository(IArticleDao articleDao) {
        this.articleDao = articleDao;
    }

    @Override
    public ArticleSeries create(long owner, String name) {
        var row = new ArticleSeriesPO();
        row.setOwnerId(owner);
        row.setName(name);
        try {
            articleDao.insertSeries(row);
            return new ArticleSeries(row.getId(), row.getName());
        } catch (DuplicateKeyException e) {
            throw SiteException.conflict("已有同名专栏，请直接选择或更换名称");
        }
    }

    @Override
    public List<ArticleSeries> owned(long owner) {
        return articleDao.ownedSeries(owner).stream()
                .map(row -> new ArticleSeries(row.getId(), row.getName())).toList();
    }

    @Override
    public List<ArticleSeries.Published> published() {
        return articleDao.publishedSeries().stream()
                .map(row -> new ArticleSeries.Published(row.getId(), row.getName(), row.getArticleCount())).toList();
    }

    @Override
    public Optional<ArticleSeries.Detail> detail(long owner, long id, boolean lock) {
        var row = articleDao.findSeries(owner, id, lock);
        if (row == null) return Optional.empty();
        var members = articleDao.seriesArticles(owner, id).stream().map(article ->
                new ArticleSeries.Entry(article.getId(), article.getTitle(), article.getArticleType(),
                        article.getStatus(), article.getVisibility(), utc(article.getDeletedAt()),
                        utc(article.getScheduledAt()))).toList();
        return Optional.of(new ArticleSeries.Detail(row.getId(), row.getName(), row.getVersion(), members));
    }

    private static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    @Override
    public boolean owns(long owner, long id) {
        return articleDao.ownsSeries(owner, id);
    }

    @Override
    public void rename(long owner, long id, String name) {
        try {
            articleDao.updateSeries(owner, id, name);
        } catch (DuplicateKeyException e) {
            throw SiteException.conflict("已有同名专栏，请更换名称");
        }
    }

    @Override
    public void reorder(long owner, long id, List<Long> order) {
        articleDao.updateSeries(owner, id, null);
        if (!order.isEmpty()) articleDao.setSeriesPositions(order);
    }

    @Override
    public void deleteAndDetach(long owner, long id) {
        articleDao.detachSeries(owner, id);
        if (articleDao.deleteSeries(owner, id) != 1) throw SiteException.conflict("专栏已变化，请刷新后重试");
    }
}
