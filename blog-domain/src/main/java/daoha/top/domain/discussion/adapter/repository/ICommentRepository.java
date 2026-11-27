package daoha.top.domain.discussion.adapter.repository;

import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.domain.discussion.model.entity.CommentStatus;
import daoha.top.types.model.PageResult;
import java.util.Optional;

/** 评论持久化边界；每种查询显式限定可见范围。 */
public interface ICommentRepository {
    PageResult<ArticleComment> publicPage(long articleId, long offset, int limit);
    PageResult<ArticleComment> readerPage(long articleId, long readerId, long offset, int limit);
    PageResult<ArticleComment> moderatorPage(long ownerId, CommentStatus status, long offset, int limit);
    boolean lockActiveReader(long readerId);
    long recentCount(long readerId);
    ArticleComment add(long articleId, long readerId, String body);
    boolean withdraw(long readerId, long id);
    /** 同时锁定目标文章和评论，再判断该管理员是否能对此评论执行状态转换。 */
    Optional<CommentStatus> lockForModeration(long ownerId, long id);
    boolean setStatus(long id, CommentStatus expected, CommentStatus target);
}
