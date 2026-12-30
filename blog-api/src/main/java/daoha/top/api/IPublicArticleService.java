package daoha.top.api;

import daoha.top.api.dto.PublicArticleResponseDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.PublicArticleSummaryDTO;
import daoha.top.api.response.Response;

/** 访客按文章网址标识读取公开详情，独立页面也使用该契约。 */
public interface IPublicArticleService {

    Response<PublicArticleResponseDTO> getBySlug(String slug);
    /** publishedDate 采用站点时区的自然日，格式 YYYY-MM-DD，省略时不限发布日期。 */
    Response<PageDTO<PublicArticleSummaryDTO>> list(String type, String tag, String keyword,
                                                   String publishedDate, String seriesId, int page, int size);
}
