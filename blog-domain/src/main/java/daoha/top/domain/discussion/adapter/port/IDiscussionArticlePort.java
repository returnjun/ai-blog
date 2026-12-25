package daoha.top.domain.discussion.adapter.port;

import java.util.Optional;

/** 评论只关心公开可读性、文章归属及是否允许新留言，文章修改仍由内容域负责。 */
public interface IDiscussionArticlePort {
    /** 页面是否包含讨论区，与普通文章是否暂停接收新评论是两条独立规则。 */
    record Topic(long id, boolean open, boolean supportsComments) {
        public Topic {
            open = supportsComments && open;
        }
    }
    Optional<Topic> findPublic(String slug);
    /** 在本次写事务结束前，防止文章同时下线或关闭留言。 */
    Optional<Topic> lockPublic(String slug);
    Optional<Topic> findOwned(long ownerId, long articleId);
    /** 仅当开关实际发生变化时返回 true。 */
    boolean setOpen(long ownerId, long articleId, boolean open);
}
