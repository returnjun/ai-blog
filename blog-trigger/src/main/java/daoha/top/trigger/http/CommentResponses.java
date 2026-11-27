package daoha.top.trigger.http;

import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.discussion.model.entity.ArticleComment;
import daoha.top.types.enums.ResponseCode;

/** 读者和审核列表采用相同的纯文本展示模型，不暴露读者邮箱。 */
final class CommentResponses {
    private CommentResponses() {}

    static ArticleCommentDTO dto(ArticleComment comment) {
        return new ArticleCommentDTO(comment.id(), comment.articleId(), comment.articleTitle(), comment.articleSlug(),
                comment.nickname(), comment.body(), comment.status().name(), comment.createdAt());
    }

    static <T> Response<T> success(T data) {
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), data);
    }
}
