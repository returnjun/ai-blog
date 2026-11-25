package daoha.top.api;

import daoha.top.api.dto.PublicArticleResponseDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.PublicArticleSummaryDTO;
import daoha.top.api.response.Response;

/** 访客按文章网址标识读取公开详情，独立页面也使用该契约。 */
public interface IPublicArticleService {

    Response<PublicArticleResponseDTO> getBySlug(String slug);
    Response<PageDTO<PublicArticleSummaryDTO>> list(String type, Long categoryId, String tag, String keyword, int page, int size);
}
