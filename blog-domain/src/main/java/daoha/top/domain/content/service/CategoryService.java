package daoha.top.domain.content.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.content.adapter.repository.ICategoryRepository;
import daoha.top.domain.content.model.entity.ArticleCategory;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** 管理员维护共享分类，访客只看到有公开分区文章的分类。 */
@Service
public class CategoryService {
    private final ICategoryRepository categories;
    private final StudioActivityService activity;

    public CategoryService(ICategoryRepository categories, StudioActivityService activity) {
        this.categories = categories;
        this.activity = activity;
    }

    public List<ArticleCategory> list(boolean publicOnly) { return categories.list(publicOnly); }

    @Transactional
    public ArticleCategory save(long owner, Long id, String name, String slug, Integer order) {
        var category = new ArticleCategory(id, name, slug, order == null ? 0 : order);
        if (id == null) {
            var created = categories.create(category);
            activity.record(owner, "CATEGORY_CREATE", created.id());
            return created;
        }
        var original = categories.find(id).orElseThrow(() -> SiteException.notFound("分类不存在"));
        if (category.equals(original)) return original;
        categories.update(category);
        activity.record(owner, "CATEGORY_EDIT", id);
        return category;
    }

    @Transactional
    public void delete(long owner, long id) {
        categories.delete(id);
        activity.record(owner, "CATEGORY_DELETE", id);
    }
}
