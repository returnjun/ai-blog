package daoha.top.trigger.http;

import daoha.top.api.IAdminArticleService;
import daoha.top.api.dto.*;
import daoha.top.api.response.Response;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.model.valobj.PublicationTimeChange;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleScheduleService;
import daoha.top.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/** 写作后台，所有查询和写入均使用已认证账号的身份。 */
@RestController
@RequestMapping("/api/v1/admin/articles")
public class AdminArticleController implements IAdminArticleService {
    private final ArticleManagementService articles;
    private final ArticleScheduleService schedules;
    private final AdminSession session;

    public AdminArticleController(ArticleManagementService articles, ArticleScheduleService schedules, AdminSession session) {
        this.articles = articles;
        this.schedules = schedules;
        this.session = session;
    }

    @Override @GetMapping
    public Response<PageDTO<ManagedArticleDTO>> list(@RequestParam(name = "inTrash", defaultValue = "false") boolean inTrash,
            @RequestParam(name = "shelf", required = false) String shelf,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "visibility", required = false) String visibility,
            @RequestParam(name = "q", required = false) String titleQuery,
            @RequestParam(name = "page", defaultValue = "1") int page, @RequestParam(name = "size", defaultValue = "20") int size) {
        var filter = ArticleManagementFilter.from(inTrash, shelf, type, visibility, titleQuery);
        var result = articles.list(session.currentId(), filter, page, size);
        return success(new PageDTO<>(result.items().stream().map(this::dto).toList(), result.total()));
    }

    @Override @GetMapping("/{id}")
    public Response<ManagedArticleDTO> detail(@PathVariable("id") long id) {
        return success(dto(articles.detail(session.currentId(), id)));
    }

    @Override @GetMapping("/about")
    public Response<ManagedArticleDTO> about() {
        return success(articles.about(session.currentId()).map(this::dto).orElse(null));
    }

    @Override @PostMapping
    public Response<ManagedArticleDTO> create(@RequestBody ArticleWriteDTO input) {
        return success(dto(articles.create(session.currentId(), content(input), PublicationTimeChange.parse(input.publicationTime()))));
    }

    @Override @PutMapping("/{id}")
    public Response<ManagedArticleDTO> save(@PathVariable("id") long id, @RequestBody ArticleWriteDTO input) {
        return success(dto(articles.save(session.currentId(), id, input.version(), content(input), false,
                PublicationTimeChange.parse(input.publicationTime()), input.publicMedia())));
    }

    @Override @PutMapping("/{id}/autosave")
    public Response<ManagedArticleDTO> autosave(@PathVariable("id") long id, @RequestBody ArticleWriteDTO input) {
        return success(dto(articles.save(session.currentId(), id, input.version(), content(input), true,
                PublicationTimeChange.parse(input.publicationTime()), java.util.List.of())));
    }

    @Override @PostMapping("/schedule")
    public Response<ManagedArticleDTO> schedule(@RequestBody ArticleWriteDTO input) {
        return scheduleArticle(null, input);
    }

    @Override @PostMapping("/{id}/schedule")
    public Response<ManagedArticleDTO> reschedule(@PathVariable("id") long id, @RequestBody ArticleWriteDTO input) {
        return scheduleArticle(id, input);
    }

    private Response<ManagedArticleDTO> scheduleArticle(Long id, ArticleWriteDTO input) {
        return success(dto(schedules.schedule(session.currentId(), id, input.version(), content(input),
                PublicationTimeChange.parse(input.publicationTime()), input.publicMedia())));
    }

    @Override @PostMapping("/{id}/cancel-schedule")
    public Response<ManagedArticleDTO> cancelSchedule(@PathVariable("id") long id, @RequestBody ArticleVersionDTO input) {
        return success(dto(schedules.cancel(session.currentId(), id, input.version())));
    }

    @Override @PostMapping("/{id}/{action:publish|offline|trash|restore}")
    public Response<ManagedArticleDTO> transition(@PathVariable("id") long id, @PathVariable("action") String action,
                                                  @RequestBody ArticleVersionDTO input) {
        return success(dto(articles.transition(session.currentId(), id, input.version(),
                PublicationAction.valueOf(action.toUpperCase(Locale.ROOT)), input.publicMedia())));
    }

    private ArticleContent content(ArticleWriteDTO request) {
        return new ArticleContent(request.slug(), request.articleType(), request.title(), request.summary(),
                request.bodyMarkdown(), request.coverMediaId(), request.tags(),
                request.visibility(), request.contentDate(), request.featuredRank(), ArticleSeries.parseId(request.seriesId()));
    }

    private ManagedArticleDTO dto(ManagedArticle article) {
        var content = article.content();
        return new ManagedArticleDTO(article.id(), content.slug(), content.articleType(), content.title(), content.summary(),
                content.bodyMarkdown(), content.coverMediaId(), content.tags(), content.visibility(),
                content.contentDate(), content.featuredRank(), article.status(), article.version(), article.createdAt(),
                article.updatedAt(), article.publishedAt(), article.deletedAt(), article.draftPublishedAt(),
                article.scheduledAt(), article.scheduleFailed(), content.seriesId(), article.seriesName());
    }

    private <T> Response<T> success(T body) {
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), body);
    }
}
