package daoha.top.api;

import daoha.top.api.dto.*;
import daoha.top.api.response.Response;

/** 已登录管理员的文章写作与状态管理契约。 */
public interface IAdminArticleService {
    Response<PageDTO<ManagedArticleDTO>> list(boolean inTrash, String shelf, String type, String visibility,
                                             String titleQuery, int page, int size);
    Response<ManagedArticleDTO> detail(long id);
    Response<ManagedArticleDTO> about();
    Response<ManagedArticleDTO> create(ArticleWriteDTO input);
    Response<ManagedArticleDTO> save(long id, ArticleWriteDTO input);
    Response<ManagedArticleDTO> autosave(long id, ArticleWriteDTO input);
    Response<ManagedArticleDTO> schedule(ArticleWriteDTO input);
    Response<ManagedArticleDTO> reschedule(long id, ArticleWriteDTO input);
    Response<ManagedArticleDTO> cancelSchedule(long id, ArticleVersionDTO input);
    Response<ManagedArticleDTO> transition(long id, String action, ArticleVersionDTO version);
}
