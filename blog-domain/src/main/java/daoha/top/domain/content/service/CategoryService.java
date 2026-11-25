package daoha.top.domain.content.service;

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
    public CategoryService(ICategoryRepository categories) { this.categories = categories; }
    public List<ArticleCategory> list(boolean publicOnly) { return categories.list(publicOnly); }

    @Transactional
    public ArticleCategory save(Long id, String name, String slug, Integer order) {
        var category = new ArticleCategory(id, name, slug, order == null ? 0 : order);
        if (id == null) return categories.create(category);
        if (categories.find(id).isEmpty()) throw SiteException.notFound("分类不存在");
        categories.update(category);
        return category;
    }
    public void delete(long id) { categories.delete(id); }
}
