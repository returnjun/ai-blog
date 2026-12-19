package daoha.top.domain.content.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.content.adapter.repository.IArticleHistory;
import daoha.top.domain.content.adapter.repository.IArticleRepository;
import daoha.top.domain.content.adapter.repository.IArticleRepository.DueArticle;
import daoha.top.domain.content.adapter.repository.ICategoryRepository;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.PublicationTimeChange;
import daoha.top.domain.media.service.MediaReferenceService.Disclosure;
import daoha.top.domain.publication.service.factory.PublicationRuleFactory;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 定时计划随文章一起做版本检查。确认预约只保存媒体授权，执行时再公开。 */
@Service
public class ArticleScheduleService {
    private final IArticleRepository articles;
    private final IArticleHistory history;
    private final ICategoryRepository categories;
    private final PublicationRuleFactory publication;
    private final StudioActivityService activity;

    public ArticleScheduleService(IArticleRepository articles, IArticleHistory history, ICategoryRepository categories,
                                  PublicationRuleFactory publication, StudioActivityService activity) {
        this.articles = articles;
        this.history = history;
        this.categories = categories;
        this.publication = publication;
        this.activity = activity;
    }

    @Transactional
    public ManagedArticle schedule(long owner, Long id, Integer version, ArticleContent input,
                                   PublicationTimeChange time, List<Long> publicMedia) {
        var at = time.scheduledTime();
        var old = id == null ? null : owned(owner, id);
        if (old != null) {
            old.requireVersion(version);
            old.requireEditable(false);
        }
        var content = input.validated(old == null);
        var approved = publicMedia == null ? List.<Long>of() : publicMedia;
        validate(owner, content, approved, Disclosure.PLAN);
        long articleId = old == null ? articles.createDraft(owner, content, null) : old.id();
        int expected = old == null ? 0 : old.version();
        if (!articles.schedule(owner, articleId, expected, content, at, approved))
            throw SiteException.conflict("文章版本已变化或预约时间已过，请重新核对");
        if (old == null) activity.record(owner, "ARTICLE_CREATE", articleId);
        else {
            if (!old.content().equals(content)) history.archive(old);
            if (old.published()) activity.record(owner, "ARTICLE_OFFLINE", articleId);
        }
        activity.record(owner, old != null && old.scheduledAt() != null ? "ARTICLE_RESCHEDULE" : "ARTICLE_SCHEDULE", articleId);
        return owned(owner, articleId);
    }

    @Transactional
    public ManagedArticle cancel(long owner, long id, Integer version) {
        var old = owned(owner, id);
        old.requireVersion(version);
        if (!articles.cancelSchedule(owner, id, version)) throw SiteException.conflict("定时发布已执行或被取消，请刷新文章");
        activity.record(owner, "ARTICLE_CANCEL_SCHEDULE", id);
        return owned(owner, id);
    }

    public List<DueArticle> due() {
        return articles.due(32);
    }

    /** 多实例或取消与执行并发时，只有同一个到期版本能提交媒体、文章和足迹。 */
    @Transactional
    public void publish(DueArticle task) {
        var article = articles.findOwned(task.owner(), task.id()).orElse(null);
        if (article == null || article.version() != task.version() || article.scheduledAt() == null
                || article.deletedAt() != null || article.scheduleFailed()) return;
        validate(task.owner(), article.content(), article.scheduledMedia(), Disclosure.DUE);
        if (!articles.publishDue(task.owner(), task.id(), task.version()))
            throw SiteException.conflict("定时发布已变化");
        activity.record(task.owner(), "ARTICLE_PUBLISH", task.id());
    }

    @Transactional
    public void markFailed(DueArticle task) {
        articles.failSchedule(task.owner(), task.id(), task.version());
    }

    private void validate(long owner, ArticleContent content, List<Long> approved, Disclosure phase) {
        publication.forWrite(owner, content, true, approved, phase, () -> {
            if (content.categoryId() != null && categories.find(content.categoryId()).isEmpty())
                throw SiteException.invalid("所选分类不存在");
        }).check();
    }

    private ManagedArticle owned(long owner, long id) {
        return articles.findOwned(owner, id).orElseThrow(() -> SiteException.notFound("文章不存在"));
    }
}
