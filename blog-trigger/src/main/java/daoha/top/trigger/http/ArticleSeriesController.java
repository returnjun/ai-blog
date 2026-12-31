package daoha.top.trigger.http;

import daoha.top.api.IArticleSeriesService;
import daoha.top.api.dto.ArticleSeriesDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
public class ArticleSeriesController implements IArticleSeriesService {
    private final ArticleSeriesService series;
    private final AdminSession session;

    public ArticleSeriesController(ArticleSeriesService series, AdminSession session) {
        this.series = series;
        this.session = session;
    }

    @Override @GetMapping("/api/v1/admin/series")
    public Response<List<ArticleSeriesDTO>> owned() {
        return success(series.owned(session.currentId()).stream().map(this::dto).toList());
    }

    @Override @PostMapping("/api/v1/admin/series")
    public Response<ArticleSeriesDTO> create(@RequestBody ArticleSeriesDTO.Create input) {
        return success(dto(series.create(session.currentId(), input.name())));
    }

    @Override @GetMapping("/api/v1/admin/series/{id}")
    public Response<ArticleSeriesDTO.Detail> detail(@PathVariable("id") long id) {
        return success(dto(series.detail(session.currentId(), id)));
    }

    @Override @PutMapping("/api/v1/admin/series/{id}")
    public Response<ArticleSeriesDTO.Detail> rename(@PathVariable("id") long id, @RequestBody ArticleSeriesDTO.Rename input) {
        return success(dto(series.rename(session.currentId(), id, input.version(), input.name())));
    }

    @Override @PutMapping("/api/v1/admin/series/{id}/order")
    public Response<ArticleSeriesDTO.Detail> reorder(@PathVariable("id") long id, @RequestBody ArticleSeriesDTO.Order input) {
        var order = input.articleIds() == null ? null : input.articleIds().stream().map(ArticleSeries::parseId).toList();
        return success(dto(series.reorder(session.currentId(), id, input.version(), order)));
    }

    @Override @DeleteMapping("/api/v1/admin/series/{id}")
    public Response<Void> delete(@PathVariable("id") long id, @RequestParam("version") String version) {
        series.delete(session.currentId(), id, version);
        return success(null);
    }

    private ArticleSeriesDTO.Detail dto(ArticleSeries.Detail item) {
        var articles = item.articles().stream().map(a -> new ArticleSeriesDTO.Entry(a.id(), a.title(),
                a.articleType(), a.status(), a.visibility(), a.deletedAt(), a.scheduledAt())).toList();
        return new ArticleSeriesDTO.Detail(item.id(), item.name(), item.version(), articles);
    }

    @Override @GetMapping("/api/v1/series")
    public Response<List<ArticleSeriesDTO.Published>> published() {
        return success(series.published().stream()
                .map(s -> new ArticleSeriesDTO.Published(s.id(), s.name(), s.articleCount())).toList());
    }

    private ArticleSeriesDTO dto(ArticleSeries item) {
        return new ArticleSeriesDTO(item.id(), item.name());
    }

    private <T> Response<T> success(T data) {
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), data);
    }
}
