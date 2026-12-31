package daoha.top.api;

import daoha.top.api.dto.ArticleSeriesDTO;
import daoha.top.api.response.Response;
import java.util.List;

public interface IArticleSeriesService {
    Response<List<ArticleSeriesDTO>> owned();
    Response<ArticleSeriesDTO> create(ArticleSeriesDTO.Create input);
    Response<ArticleSeriesDTO.Detail> detail(long id);
    Response<ArticleSeriesDTO.Detail> rename(long id, ArticleSeriesDTO.Rename input);
    Response<ArticleSeriesDTO.Detail> reorder(long id, ArticleSeriesDTO.Order input);
    Response<Void> delete(long id, String version);
    Response<List<ArticleSeriesDTO.Published>> published();
}
