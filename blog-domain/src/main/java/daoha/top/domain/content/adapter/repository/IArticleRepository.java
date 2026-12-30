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
import java.time.Instant;
import java.util.List;

/** 内容域所需的文章读取能力，由基础设施层实现。 */
public interface IArticleRepository {
    /** 按网址标识读取公开、已发布且未进入回收站的文章，其他情况返回空。 */
    Optional<PublicArticleEntity> findPublicBySlug(String slug);
    PageResult<PublicArticleSummary> search(ArticleSearch filter, long offset, int size);
    Optional<ManagedArticle> findOwned(long owner, long id);
    Optional<ManagedArticle> findOwnedBySlug(long owner, String slug);
    PageResult<ManagedArticle> listOwned(long owner, ArticleManagementFilter filter, long offset, int size);
    long createDraft(long owner, ArticleContent content, java.time.Instant draftPublishedAt);
    boolean save(long owner, long id, int version, Long previousSeriesId, ArticleContent content, boolean autosave,
                 java.time.Instant publishedAt, java.time.Instant draftPublishedAt);
    boolean transition(long owner, long id, int version, PublicationAction action);
    boolean publishPublic(long owner, long id, int version, java.time.Instant publishedAt);
    record DueArticle(long owner, long id, int version) {}
    boolean schedule(long owner, long id, int version, Long previousSeriesId, ArticleContent content, Instant at, List<Long> publicMedia);
    boolean cancelSchedule(long owner, long id, int version);
    List<DueArticle> due(int limit);
    boolean publishDue(long owner, long id, int version);
    boolean failSchedule(long owner, long id, int version);
}
