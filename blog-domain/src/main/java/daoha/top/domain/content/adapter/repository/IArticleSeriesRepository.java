package daoha.top.domain.content.adapter.repository;

import daoha.top.domain.content.model.entity.ArticleSeries;
import java.util.List;
import java.util.Optional;

public interface IArticleSeriesRepository {
    ArticleSeries create(long owner, String name);
    List<ArticleSeries> owned(long owner);
    List<ArticleSeries.Published> published();
    Optional<ArticleSeries.Detail> detail(long owner, long id, boolean lock);
    boolean owns(long owner, long id);
    void rename(long owner, long id, String name);
    void reorder(long owner, long id, List<Long> order);
    void deleteAndDetach(long owner, long id);
}
