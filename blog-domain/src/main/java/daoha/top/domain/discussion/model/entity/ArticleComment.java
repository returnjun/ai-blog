package daoha.top.domain.discussion.model.entity;

import java.time.Instant;

/** 独立的文章评论，展示昵称取自读者账号；文章改名、改网址后仍按 ID 关联。 */
public record ArticleComment(long id, long articleId, String articleTitle, String articleSlug, long readerId,
                             String nickname, String body, CommentStatus status, Instant createdAt) {}
