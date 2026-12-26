package daoha.top.domain.content.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.content.adapter.repository.IArticleSeoRepository;
import daoha.top.domain.content.model.valobj.ArticleSeo;
import daoha.top.domain.content.model.valobj.ContentSlug;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ArticleSeoService {
    private final IArticleSeoRepository seo;
    private final StudioActivityService activity;

    public ArticleSeoService(IArticleSeoRepository seo, StudioActivityService activity) {
        this.seo = seo;
        this.activity = activity;
    }

    public ArticleSeo get(long owner, long articleId) {
        return seo.findOwned(owner, articleId).orElseThrow(() -> SiteException.notFound("文章不存在"));
    }

    @Transactional
    public ArticleSeo save(long owner, long articleId, ArticleSeo input) {
        var saved = seo.save(owner, articleId, input);
        activity.record(owner, "ARTICLE_SEO", articleId);
        return saved;
    }

    public String redirect(String oldSlug) {
        if (!ContentSlug.isValid(oldSlug, 160)) throw SiteException.notFound("网址不存在");
        return seo.redirect(oldSlug).orElseThrow(() -> SiteException.notFound("网址不存在"));
    }
}
