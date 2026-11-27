package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.ArticleCommentPO;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 每份列表及计数使用同一个范围，所有用户输入均由 MyBatis 绑定。 */
@Mapper
public interface IArticleCommentDao {
    record ArticleGate(long id, boolean open) {}
    record Scope(Long articleId, Long readerId, Long ownerId, String status) {}
    ArticleGate publicGate(@Param("slug") String slug, @Param("lock") boolean lock);
    ArticleGate ownedGate(@Param("ownerId") long ownerId, @Param("id") long id);
    int configure(@Param("ownerId") long ownerId, @Param("id") long id, @Param("open") boolean open);
    List<ArticleCommentPO> list(@Param("scope") Scope scope, @Param("offset") long offset, @Param("limit") int limit);
    long count(@Param("scope") Scope scope);
    Long lockActiveReader(@Param("readerId") long readerId);
    long recentCount(@Param("readerId") long readerId);
    int insertPending(ArticleCommentPO row);
    ArticleCommentPO findById(@Param("id") long id);
    int withdraw(@Param("readerId") long readerId, @Param("id") long id);
    String lockForModeration(@Param("ownerId") long ownerId, @Param("id") long id);
    int setStatus(@Param("id") long id, @Param("expected") String expected, @Param("target") String target);
}
