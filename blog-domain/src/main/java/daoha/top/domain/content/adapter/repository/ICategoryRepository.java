package daoha.top.domain.content.adapter.repository;

import daoha.top.domain.content.model.entity.ArticleCategory;
import java.util.List;
import java.util.Optional;

/** 共享主题分类与公开分类列表。 */
public interface ICategoryRepository {
    List<ArticleCategory> list(boolean publicOnly);
    Optional<ArticleCategory> find(long id);
    ArticleCategory create(ArticleCategory category);
    void update(ArticleCategory category);
    void delete(long id);
}
