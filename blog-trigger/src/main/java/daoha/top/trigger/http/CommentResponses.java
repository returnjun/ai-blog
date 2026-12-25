package daoha.top.trigger.http;

import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.types.enums.ResponseCode;

/** 本人标记按会话身份计算，站主管理和未登录访问都不标记。 */
final class CommentResponses {
    private CommentResponses() {}

    static ArticleCommentDTO dto(ArticleComment comment, Long viewerId) {
        return new ArticleCommentDTO(comment.id(), comment.articleId(), comment.articleTitle(), comment.articleSlug(),
                comment.nickname(), comment.body(), comment.status().name(), comment.createdAt(),
                viewerId != null && viewerId == comment.readerId());
    }

    static <T> Response<T> success(T data) {
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), data);
    }
}
