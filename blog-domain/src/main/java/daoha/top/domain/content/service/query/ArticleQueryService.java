package daoha.top.domain.content.service.query;

import daoha.top.domain.content.adapter.repository.IArticleRepository;
import daoha.top.domain.content.model.entity.PublicArticleEntity;
import daoha.top.domain.content.model.entity.PublicArticleSummary;
import daoha.top.domain.content.service.IArticleQueryService;
import daoha.top.domain.content.service.InvalidArticleSlugException;
import org.springframework.stereotype.Service;

import java.util.Optional;
import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.domain.content.model.valobj.ArticleSearch;
import daoha.top.types.model.PageResult;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 校验公开文章的网址标识，并通过内容仓储读取访客可见的文章。 */
@Service
public class ArticleQueryService implements IArticleQueryService {
    private final IArticleRepository articleRepository;

    public ArticleQueryService(IArticleRepository articleRepository) {
        this.articleRepository = articleRepository;
    }

    @Override
    public Optional<PublicArticleEntity> findPublicBySlug(String slug) {
        if (!ContentSlug.isValid(slug, 160)) {
            throw new InvalidArticleSlugException();
        }
        return articleRepository.findPublicBySlug(slug);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<PublicArticleSummary> search(ArticleSearch filter, int page, int size) {
        return articleRepository.search(filter, ArticlePagination.offset(page, size), size);
    }
}
