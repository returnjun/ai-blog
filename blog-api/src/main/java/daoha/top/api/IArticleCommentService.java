package daoha.top.api;

import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.response.Response;

/** 访客可以读公开评论，登录读者可发言、查看本人状态并撤回。 */
public interface IArticleCommentService {
    Response<ArticleCommentDTO.Thread> list(String slug, int page, int pageSize);
    Response<ArticleCommentDTO.Thread> mine(String slug, int page, int pageSize);
    Response<ArticleCommentDTO> submit(String slug, ArticleCommentDTO.Write input);
    Response<Void> withdraw(long id);
}
