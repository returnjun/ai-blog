package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

/** 评论展示契约只包含公开昵称、文章标识与纯文本正文。 */
public record ArticleCommentDTO(long id, long articleId, String articleTitle, String articleSlug,
                                String nickname, String body, String status, Instant createdAt) {
    /** 公开或本人可见的当前页，total 只统计该视角可见的记录。 */
    public record Thread(boolean open, long total, int page, int pageSize, List<ArticleCommentDTO> items) {}
    public record Write(String body) {}
    public record Moderation(String status) {}
    public record Settings(Boolean open) {}
}
