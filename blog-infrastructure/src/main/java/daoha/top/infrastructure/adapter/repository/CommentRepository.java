package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.discussion.adapter.repository.ICommentRepository;
import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.domain.discussion.model.entity.CommentStatus;
import daoha.top.infrastructure.dao.IArticleCommentDao;
import daoha.top.infrastructure.dao.po.ArticleCommentPO;
import daoha.top.types.model.PageResult;
import java.time.ZoneOffset;
import org.springframework.stereotype.Repository;

/** 查询仅包含仍在展示的评论，移除时由数据库同时校验身份和当前状态。 */
@Repository
public class CommentRepository implements ICommentRepository {
    private final IArticleCommentDao dao;

    public CommentRepository(IArticleCommentDao dao) { this.dao = dao; }

    @Override public PageResult<ArticleComment> publicPage(long articleId, long offset, int limit) {
        return page(new IArticleCommentDao.Scope(articleId, null, null), offset, limit);
    }

    @Override public PageResult<ArticleComment> readerPage(long articleId, long readerId, long offset, int limit) {
        return page(new IArticleCommentDao.Scope(articleId, readerId, null), offset, limit);
    }

    @Override public PageResult<ArticleComment> ownerPage(long ownerId, long offset, int limit) {
        return page(new IArticleCommentDao.Scope(null, null, ownerId), offset, limit);
    }

    @Override public boolean lockActiveReader(long readerId) {
        return dao.lockActiveReader(readerId) != null;
    }

    @Override public long recentCount(long readerId) {
        return dao.recentCount(readerId);
    }

    @Override public ArticleComment add(long articleId, long readerId, String body) {
        var row = new ArticleCommentPO();
        row.setReaderId(readerId);
        row.setArticleId(articleId);
        row.setBody(body);
        dao.publish(row);
        return toComment(dao.findById(row.getId()));
    }

    @Override public boolean withdraw(long readerId, long id) { return dao.withdraw(readerId, id) == 1; }

    @Override public boolean deleteByOwner(long ownerId, long id) {
        return dao.deleteByOwner(ownerId, id) == 1;
    }

    private PageResult<ArticleComment> page(IArticleCommentDao.Scope scope, long offset, int limit) {
        var items = dao.list(scope, offset, limit).stream().map(this::toComment).toList();
        return new PageResult<>(items, dao.count(scope));
    }

    private ArticleComment toComment(ArticleCommentPO row) {
        return new ArticleComment(row.getId(), row.getArticleId(), row.getArticleTitle(), row.getArticleSlug(),
                row.getReaderId(), row.getNickname(), row.getBody(), CommentStatus.valueOf(row.getStatus()),
                row.getCreatedAt().toInstant(ZoneOffset.UTC));
    }
}
