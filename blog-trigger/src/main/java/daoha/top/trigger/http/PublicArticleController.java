package daoha.top.trigger.http;

import daoha.top.api.IPublicArticleService;
import daoha.top.api.dto.PublicArticleResponseDTO;
import daoha.top.api.dto.PublicArticleSeoDTO;
import daoha.top.api.dto.PageDTO;
import daoha.top.api.dto.PublicArticleSummaryDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.content.model.entity.PublicArticleEntity;
import daoha.top.domain.content.model.entity.PublicArticleSummary;
import daoha.top.domain.content.model.valobj.ArticleSearch;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.domain.content.service.IArticleQueryService;
import daoha.top.domain.content.service.InvalidArticleSlugException;
import daoha.top.types.enums.ResponseCode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

/** 将访客请求交给内容领域，向客户端返回公开详情及对应的 HTTP 状态。 */
@RestController
public class PublicArticleController implements IPublicArticleService {

    private final IArticleQueryService articles;

    public PublicArticleController(IArticleQueryService articles) {
        this.articles = articles;
    }

    @Override
    @GetMapping("/api/v1/articles/{slug}")
    public Response<PublicArticleResponseDTO> getBySlug(@PathVariable("slug") String slug) {
        PublicArticleEntity article = articles.findPublicBySlug(slug).orElseThrow(ArticleNotFoundException::new);
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), dto(article));
    }

    @Override
    @GetMapping("/api/v1/articles")
    public Response<PageDTO<PublicArticleSummaryDTO>> list(@RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "tag", required = false) String tag,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "publishedDate", required = false) String publishedDate,
            @RequestParam(name = "seriesId", required = false) String seriesId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        var result = articles.search(ArticleSearch.parse(type, tag, keyword, publishedDate, seriesId), page, size);
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(),
                new PageDTO<>(result.items().stream().map(this::summary).toList(), result.total()));
    }

    private PublicArticleResponseDTO dto(PublicArticleEntity article) {
        return new PublicArticleResponseDTO(article.id(), article.slug(), article.articleType(), article.title(),
                article.summary(), article.bodyMarkdown(), article.coverMediaId(),
                article.tags(), article.contentDate(), article.publishedAt(), article.updatedAt(), seo(article.seo()),
                article.seriesId(), article.seriesName());
    }

    private PublicArticleSummaryDTO summary(PublicArticleSummary article) {
        return new PublicArticleSummaryDTO(article.id(), article.slug(), article.articleType(), article.title(),
                article.summary(), article.coverMediaId(), article.tags(),
                article.contentDate(), article.publishedAt(), article.updatedAt(), seo(article.seo()),
                article.seriesId(), article.seriesName());
    }

    private PublicArticleSeoDTO seo(ArticleSeo fields) {
        if (fields == null || fields.automatic()) return null;
        return new PublicArticleSeoDTO(fields.title(), fields.description(), fields.coverAlt(), fields.noIndex());
    }

    @ExceptionHandler(InvalidArticleSlugException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Response<Void> invalidSlug() {
        return new Response<>(ResponseCode.ILLEGAL_PARAMETER.getCode(), ResponseCode.ILLEGAL_PARAMETER.getInfo(), null);
    }

    /** 对私密、草稿、已下线、回收站和缺失的文章返回同一结果。 */
    @ExceptionHandler(ArticleNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Response<Void> articleNotFound() {
        return new Response<>(ResponseCode.ARTICLE_NOT_FOUND.getCode(), ResponseCode.ARTICLE_NOT_FOUND.getInfo(), null);
    }

    private static class ArticleNotFoundException extends RuntimeException {
    }
}
