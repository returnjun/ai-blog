package daoha.top.infrastructure.dao.po;

import java.time.LocalDateTime;
import lombok.Data;

/** article_comment 数据与联查展示字段；邮箱、登录凭据不会进入评论查询。 */
@Data
public class ArticleCommentPO {
    private Long id;
    private Long articleId;
    private Long readerId;
    private String articleTitle;
    private String articleSlug;
    private String nickname;
    private String body;
    private String status;
    private LocalDateTime createdAt;
}
