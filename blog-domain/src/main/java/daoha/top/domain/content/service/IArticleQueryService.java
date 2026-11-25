package daoha.top.domain.content.service;

import daoha.top.domain.content.model.entity.PublicArticleEntity;
import daoha.top.domain.content.model.entity.PublicArticleSummary;
import daoha.top.domain.content.model.valobj.ArticleSearch;
import daoha.top.types.model.PageResult;

import java.util.Optional;

/** 访客阅读文章的领域服务。 */
public interface IArticleQueryService {
    /**
     * 按文章网址标识查询详情；找不到可公开阅读的内容时返回空。
     * @throws InvalidArticleSlugException 标识格式不符合约定
     */
    Optional<PublicArticleEntity> findPublicBySlug(String slug);
    /** 同一读事务下检索访客可见文章并统计总数。 */
    PageResult<PublicArticleSummary> search(ArticleSearch filter, int page, int size);
}
