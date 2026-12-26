package daoha.top.domain.content.adapter.repository;

import daoha.top.domain.content.model.valobj.ArticleSeo;
import java.util.Optional;

public interface IArticleSeoRepository {
    Optional<ArticleSeo> findOwned(long owner, long articleId);
    ArticleSeo save(long owner, long articleId, ArticleSeo input);
    Optional<String> redirect(String oldSlug);
}
