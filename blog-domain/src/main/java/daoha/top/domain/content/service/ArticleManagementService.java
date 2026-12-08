package daoha.top.domain.content.service;

import daoha.top.domain.content.adapter.repository.IArticleRepository;
import daoha.top.domain.content.adapter.repository.ICategoryRepository;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.service.query.ArticlePagination;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理端文章用例。在同一事务内完成归属、版本、媒体引用校验和条件写入。 */
@Service
public class ArticleManagementService {
    private final IArticleRepository articles;
    private final ICategoryRepository categories;
    private final PublicationRuleFactory publication;

    public ArticleManagementService(IArticleRepository articles, ICategoryRepository categories, PublicationRuleFactory publication) {
        this.articles = articles;
        this.categories = categories;
        this.publication = publication;
    }

    public ManagedArticle detail(long owner, long id) {
        return articles.findOwned(owner, id).orElseThrow(() -> SiteException.notFound("文章不存在"));
    }

    @Transactional(readOnly = true)
    public PageResult<ManagedArticle> list(long owner, ArticleManagementFilter filter, int page, int size) {
        return articles.listOwned(owner, filter, ArticlePagination.offset(page, size), size);
    }

    @Transactional
    public ManagedArticle create(long owner, ArticleContent input) {
        var content = input.validated(true);
        publication.forWrite(owner, content, false, () -> requireCategory(content)).check();
        return detail(owner, articles.createDraft(owner, content));
    }

    @Transactional
    public ManagedArticle save(long owner, long id, Integer version, ArticleContent input, boolean autosave) {
        var old = detail(owner, id);
        old.requireVersion(version);
        old.requireEditable(autosave);
        var content = input.validated(false);
        publication.forWrite(owner, content, old.published(), () -> requireCategory(content)).check();
        requireChange(articles.save(owner, id, version, content, autosave));
        return detail(owner, id);
    }

    @Transactional
    public ManagedArticle transition(long owner, long id, Integer version, PublicationAction action) {
        var old = detail(owner, id);
        old.requireVersion(version);
        publication.forTransition(owner, old.content(), old.status(), old.deletedAt() != null,
                action, "文章当前状态不支持此操作").check();
        requireChange(articles.transition(owner, id, version, action));
        return detail(owner, id);
    }

    private void requireCategory(ArticleContent content) {
        if (content.categoryId() != null && categories.find(content.categoryId()).isEmpty())
            throw SiteException.invalid("所选分类不存在");
    }

    private void requireChange(boolean changed) {
        if (!changed) throw SiteException.conflict("文章已发生变化，请重新加载后重试");
    }
}
