package daoha.top.api;

import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.response.Response;

/** 访客可以读公开评论，登录读者可直接发表、查看和撤回自己的评论。 */
public interface IArticleCommentService {
    Response<ArticleCommentDTO.Thread> list(String slug, int page, int pageSize);
    Response<ArticleCommentDTO.Thread> mine(String slug, int page, int pageSize);
    Response<ArticleCommentDTO> submit(String slug, ArticleCommentDTO.Write input);
    Response<Void> withdraw(long id);
}
