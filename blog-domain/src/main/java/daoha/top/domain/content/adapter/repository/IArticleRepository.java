package daoha.top.domain.content.adapter.repository;

import daoha.top.domain.content.model.entity.PublicArticleEntity;
import daoha.top.domain.content.model.entity.PublicArticleSummary;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.model.valobj.ArticleSearch;
import daoha.top.types.model.PageResult;

import java.util.Optional;

/** 内容域所需的文章读取能力，由基础设施层实现。 */
public interface IArticleRepository {
    /** 按网址标识读取公开、已发布且未进入回收站的文章，其他情况返回空。 */
    Optional<PublicArticleEntity> findPublicBySlug(String slug);
    PageResult<PublicArticleSummary> search(ArticleSearch filter, long offset, int size);
    Optional<ManagedArticle> findOwned(long owner, long id);
    PageResult<ManagedArticle> listOwned(long owner, ArticleManagementFilter filter, long offset, int size);
    long createDraft(long owner, ArticleContent content);
    boolean save(long owner, long id, int version, ArticleContent content, boolean autosave);
    boolean transition(long owner, long id, int version, PublicationAction action);
}
