package daoha.top.trigger.http;

import daoha.top.api.IArticleSeoService;
import daoha.top.api.response.Response;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.domain.content.service.ArticleSeoService;
import daoha.top.types.exception.SiteException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ArticleSeoController implements IArticleSeoService {
    private final ArticleSeoService seo;
    private final AdminSession session;

    public ArticleSeoController(ArticleSeoService seo, AdminSession session) {
        this.seo = seo;
        this.session = session;
    }

    @Override @GetMapping("/admin/articles/{id}/seo")
    public Response<Settings> get(@PathVariable("id") long id) {
        return settings(seo.get(session.currentId(), id));
    }

    @Override @PutMapping("/admin/articles/{id}/seo")
    public Response<Settings> save(@PathVariable("id") long id, @RequestBody Settings input) {
        if (input.version() == null) throw SiteException.invalid("请提供当前 SEO 版本");
        var selected = new ArticleSeo(input.title(), input.description(), input.coverAlt(),
                Boolean.TRUE.equals(input.noIndex()), input.version());
        return settings(seo.save(session.currentId(), id, selected));
    }

    @Override @GetMapping("/seo/redirects/{slug}")
    public Response<Redirect> redirect(@PathVariable("slug") String slug) {
        return new Response<>("0000", "成功", new Redirect(seo.redirect(slug)));
    }

    private Response<Settings> settings(ArticleSeo item) {
        return new Response<>("0000", "成功", new Settings(item.title(), item.description(),
                item.coverAlt(), item.noIndex(), item.version()));
    }
}
