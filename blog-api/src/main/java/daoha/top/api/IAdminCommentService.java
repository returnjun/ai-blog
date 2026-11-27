package daoha.top.api;

import daoha.top.api.dto.ArticleCommentDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.response.Response;

/** 站主审核自己文章下的评论，并按文章开放或关闭新留言。 */
public interface IAdminCommentService {
    Response<PageDTO<ArticleCommentDTO>> list(String status, int page, int pageSize);
    Response<Void> moderate(long id, ArticleCommentDTO.Moderation input);
    Response<ArticleCommentDTO.Settings> settings(long id);
    Response<ArticleCommentDTO.Settings> configure(long id, ArticleCommentDTO.Settings input);
}
