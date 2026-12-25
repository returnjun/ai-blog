package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.discussion.adapter.port.IDiscussionArticlePort;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.infrastructure.dao.IArticleCommentDao;
import daoha.top.types.exception.SiteException;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 使用文章 Mapper 的公开条件作为评论领域访问文章的窄接口。 */
@Repository
public class DiscussionArticleAdapter implements IDiscussionArticlePort {
    private final IArticleCommentDao dao;

    public DiscussionArticleAdapter(IArticleCommentDao dao) { this.dao = dao; }

    @Override public Optional<Topic> findPublic(String slug) { return publicTopic(slug, false); }
    @Override public Optional<Topic> lockPublic(String slug) { return publicTopic(slug, true); }
    @Override public Optional<Topic> findOwned(long ownerId, long articleId) { return topic(dao.ownedGate(ownerId, articleId)); }
    @Override public boolean setOpen(long ownerId, long articleId, boolean open) {
        return dao.configure(ownerId, articleId, open) == 1;
    }

    private Optional<Topic> topic(IArticleCommentDao.ArticleGate row) {
        return Optional.ofNullable(row).map(gate ->
                new Topic(gate.id(), gate.open(), ArticleContent.supportsComments(gate.slug())));
    }

    private Optional<Topic> publicTopic(String slug, boolean lock) {
        if (!ContentSlug.isValid(slug, 160)) throw SiteException.invalid("文章网址标识格式无效");
        return topic(dao.publicGate(slug, lock));
    }
}
