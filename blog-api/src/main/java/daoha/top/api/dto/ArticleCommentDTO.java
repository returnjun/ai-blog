package daoha.top.api.dto;

import java.time.Instant;
import java.util.List;

/** mine 仅表示评论是否由当前读者发表，不传递读者账号标识。 */
public record ArticleCommentDTO(long id, long articleId, String articleTitle, String articleSlug,
                                String nickname, String body, String status, Instant createdAt, boolean mine) {
    /** 公开或本人可见的当前页，total 只统计该视角可见的记录。 */
    public record Thread(boolean open, long total, int page, int pageSize, List<ArticleCommentDTO> items) {}
    public record Write(String body) {}
    public record Settings(Boolean open) {}
}
