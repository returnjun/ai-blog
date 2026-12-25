package daoha.top.domain.discussion.adapter.repository;

import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.types.model.PageResult;

/** 评论持久化边界；每种查询显式限定可见范围。 */
public interface ICommentRepository {
    PageResult<ArticleComment> publicPage(long articleId, long offset, int limit);
    PageResult<ArticleComment> readerPage(long articleId, long readerId, long offset, int limit);
    PageResult<ArticleComment> ownerPage(long ownerId, long offset, int limit);
    boolean lockActiveReader(long readerId);
    long recentCount(long readerId);
    ArticleComment add(long articleId, long readerId, String body);
    boolean withdraw(long readerId, long id);
    boolean deleteByOwner(long ownerId, long id);
}
