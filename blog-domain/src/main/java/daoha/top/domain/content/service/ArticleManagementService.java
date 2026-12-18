package daoha.top.domain.content.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.content.adapter.repository.IArticleRepository;
import daoha.top.domain.content.adapter.repository.IArticleHistory;
import daoha.top.domain.content.adapter.repository.ICategoryRepository;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.model.valobj.PublicationTimeChange;
import daoha.top.domain.content.service.query.ArticlePagination;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/** 管理端文章用例。在同一事务内完成归属、版本、媒体引用校验和条件写入。 */
@Service
public class ArticleManagementService {
    private final IArticleRepository articles;
    private final IArticleHistory history;
    private final ICategoryRepository categories;
    private final PublicationRuleFactory publication;
    private final StudioActivityService activity;

    public ArticleManagementService(IArticleRepository articles, ICategoryRepository categories, PublicationRuleFactory publication,
                                    IArticleHistory history, StudioActivityService activity) {
        this.articles = articles;
        this.history = history;
        this.categories = categories;
        this.publication = publication;
        this.activity = activity;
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
        return create(owner, input, PublicationTimeChange.KEEP);
    }

    @Transactional
    public ManagedArticle create(long owner, ArticleContent input, PublicationTimeChange time) {
        var content = input.validated(true);
        publication.forWrite(owner, content, false, () -> requireCategory(content)).check();
        long id = articles.createDraft(owner, content, time.resolve(null, true));
        activity.record(owner, "ARTICLE_CREATE", id);
        return detail(owner, id);
    }

    @Transactional
    public ManagedArticle save(long owner, long id, Integer version, ArticleContent input, boolean autosave) {
        return save(owner, id, version, input, autosave, PublicationTimeChange.KEEP, List.of());
    }

    @Transactional
    public ManagedArticle save(long owner, long id, Integer version, ArticleContent input, List<Long> publicMedia) {
        return save(owner, id, version, input, false, PublicationTimeChange.KEEP, publicMedia);
    }

    @Transactional
    public ManagedArticle applyReview(long owner, long id, int version, IArticleHistory.Snapshot review,
                                      List<Long> publicMedia) {
        var time = review.publishedAt() == null ? PublicationTimeChange.KEEP
                : new PublicationTimeChange(true, review.publishedAt());
        return save(owner, id, version, review.content(), false, time, publicMedia);
    }

    @Transactional
    public ManagedArticle save(long owner, long id, Integer version, ArticleContent input, boolean autosave,
                               PublicationTimeChange time, List<Long> publicMedia) {
        var old = detail(owner, id);
        old.requireVersion(version);
        old.requireEditable(autosave);
        old.requireUnscheduled();
        boolean draft = "DRAFT".equals(old.status());
        var previous = draft ? old.draftPublishedAt() : old.publishedAt();
        var selected = time.resolve(previous, draft);
        boolean changedTime = !Objects.equals(previous, selected);
        var content = input.validated(false);
        publication.forWrite(owner, content, old.published(), publicMedia, () -> requireCategory(content)).check();
        requireChange(articles.save(owner, id, version, content, autosave,
                draft ? null : selected, draft ? selected : null));
        if (!autosave) history.archive(old);
        // 自动保存沿用版本控制，只有规范化后的内容发生变化才计入创作记录。
        if (!autosave || changedTime || !content.equals(old.content())) {
            String operation = autosave ? "ARTICLE_AUTOSAVE" : "ARTICLE_EDIT";
            if (!autosave && !old.content().visibility().equals(content.visibility())
                    && old.content().withVisibility(content.visibility()).equals(content)
                    && !changedTime) {
                operation = "ARTICLE_VISIBILITY";
            }
            activity.record(owner, operation, id);
        }
        return detail(owner, id);
    }

    @Transactional
    public ManagedArticle transition(long owner, long id, Integer version, PublicationAction action) {
        return transition(owner, id, version, action, List.of());
    }

    @Transactional
    public ManagedArticle transition(long owner, long id, Integer version, PublicationAction action, List<Long> publicMedia) {
        var old = detail(owner, id);
        old.requireVersion(version);
        if (action == PublicationAction.PUBLISH) old.requireUnscheduled();
        publication.forTransition(owner, old.content(), old.status(), old.deletedAt() != null,
                action, "文章当前状态不支持此操作", publicMedia).check();
        requireChange(articles.transition(owner, id, version, action));
        activity.record(owner, "ARTICLE_" + action.name(), id);
        return detail(owner, id);
    }

    /** 公开发文必须按目标可见性核对媒体。日期、可见性与状态共用一次版本条件写入。 */
    @Transactional
    public ManagedArticle publishPublic(long owner, long id, int version, java.time.Instant publishedAt,
                                        List<Long> publicMedia) {
        var article = detail(owner, id);
        article.requireVersion(version);
        article.requireUnscheduled();
        var target = article.content().withVisibility("PUBLIC");
        publication.forTransition(owner, target, article.status(), article.deletedAt() != null,
                PublicationAction.PUBLISH, "仅可公开发布草稿或重新发布已下线的文章", publicMedia).check();
        requireChange(articles.publishPublic(owner, id, version, publishedAt));
        activity.record(owner, "ARTICLE_PUBLISH", id);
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
