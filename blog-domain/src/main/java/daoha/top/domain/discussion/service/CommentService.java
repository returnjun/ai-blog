package daoha.top.domain.discussion.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.discussion.adapter.port.IDiscussionArticlePort;
import daoha.top.domain.discussion.adapter.repository.ICommentRepository;
import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.domain.discussion.model.entity.CommentStatus;
import daoha.top.types.exception.SiteException;
import daoha.top.types.model.PageResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 协调文章公开规则、读者留言和站主审核，直接访问评论链接也要重新判断文章可见性。 */
@Service
public class CommentService {
    public record ThreadPage(boolean open, PageResult<ArticleComment> comments) {}
    private final IDiscussionArticlePort articles;
    private final ICommentRepository comments;
    private final StudioActivityService activity;

    public CommentService(IDiscussionArticlePort articles, ICommentRepository comments, StudioActivityService activity) {
        this.articles = articles;
        this.comments = comments;
        this.activity = activity;
    }

    /** 开关、记录和数量来自同一数据库快照，关闭新留言后仍可阅读历史记录。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ThreadPage list(String slug, Long readerId, int page, int size) {
        long start = offset(page, size);
        var article = articles.findPublic(slug).orElseThrow(this::missingArticle);
        var result = readerId == null ? comments.publicPage(article.id(), start, size)
                : comments.readerPage(article.id(), readerId, start, size);
        return new ThreadPage(article.open(), result);
    }

    @Transactional
    public ArticleComment submit(String slug, long readerId, String body) {
        String text = body == null ? "" : body.strip().replace("\r\n", "\n").replace('\r', '\n');
        if (text.isBlank() || text.codePointCount(0, text.length()) > 2000
                || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            throw SiteException.invalid("请输入 1 至 2000 字的纯文本评论");
        }
        // 先按读者串行化额度判定；已撤回的记录仍占本分钟配额。
        if (!comments.lockActiveReader(readerId)) throw SiteException.conflict("读者账号已停用");
        var article = articles.lockPublic(slug).orElseThrow(this::missingArticle);
        if (!article.open()) throw SiteException.conflict("本文已关闭新评论");
        if (comments.recentCount(readerId) >= 5) throw new CommentRateExceeded();
        return comments.add(article.id(), readerId, text);
    }

    @Transactional
    public void withdraw(long readerId, long id) {
        if (!comments.withdraw(readerId, id)) throw SiteException.notFound("评论不存在或已撤回");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<ArticleComment> moderationQueue(long ownerId, String status, int page, int size) {
        return comments.moderatorPage(ownerId, CommentStatus.parse(status), offset(page, size), size);
    }

    @Transactional
    public void moderate(long ownerId, long id, String status) {
        var target = CommentStatus.parse(status);
        if (target != CommentStatus.APPROVED && target != CommentStatus.REJECTED && target != CommentStatus.HIDDEN) {
            throw SiteException.invalid("审核操作只支持通过、驳回或隐藏");
        }
        var current = comments.lockForModeration(ownerId, id).orElseThrow(() -> SiteException.notFound("评论不存在"));
        if (current == target) return;
        if (!current.permitsModerationTo(target) || !comments.setStatus(id, current, target)) {
            throw SiteException.conflict("评论状态已变化，请刷新后重试");
        }
        activity.record(ownerId, "COMMENT_MODERATE", id);
    }

    public boolean settings(long ownerId, long articleId) {
        return articles.findOwned(ownerId, articleId).orElseThrow(this::missingArticle).open();
    }

    @Transactional
    public boolean configure(long ownerId, long articleId, Boolean open) {
        if (open == null) throw SiteException.invalid("请指定是否开放新评论");
        if (articles.setOpen(ownerId, articleId, open)) {
            activity.record(ownerId, "COMMENT_CONFIG", articleId);
        }
        return settings(ownerId, articleId);
    }

    private long offset(int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("页码须为正数，每页可选 1 至 100 条");
        return (long) (page - 1) * size;
    }

    private SiteException missingArticle() {
        return SiteException.notFound("文章不存在");
    }
}
