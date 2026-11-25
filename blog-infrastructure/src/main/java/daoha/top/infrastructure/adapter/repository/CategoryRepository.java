package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.content.adapter.repository.ICategoryRepository;
import daoha.top.domain.content.model.entity.ArticleCategory;
import daoha.top.infrastructure.dao.ICategoryDao;
import daoha.top.infrastructure.dao.po.CategoryPO;
import daoha.top.types.exception.SiteException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

/** 基于分类表的仓储，关联文章的外键保护覆盖私密内容与回收站。 */
@Repository
public class CategoryRepository implements ICategoryRepository {
    private final ICategoryDao categories;
    public CategoryRepository(ICategoryDao categories) { this.categories = categories; }

    @Override
    public List<ArticleCategory> list(boolean publicOnly) {
        return (publicOnly ? categories.listPublic() : categories.listAll()).stream().map(this::fromRow).toList();
    }
    @Override
    public Optional<ArticleCategory> find(long id) {
        return Optional.ofNullable(categories.findById(id)).map(this::fromRow);
    }
    @Override
    public ArticleCategory create(ArticleCategory category) {
        var row = toRow(category);
        try {
            categories.insert(row);
            return fromRow(row);
        } catch (DuplicateKeyException conflict) {
            throw SiteException.conflict("分类名称或地址已存在");
        }
    }
    @Override
    public void update(ArticleCategory category) {
        try {
            if (categories.update(toRow(category)) == 0) throw SiteException.notFound("分类不存在");
        } catch (DuplicateKeyException conflict) {
            throw SiteException.conflict("分类名称或地址已存在");
        }
    }
    @Override
    public void delete(long id) {
        try {
            if (categories.deleteById(id) == 0) throw SiteException.notFound("分类不存在");
        } catch (DataIntegrityViolationException referenced) {
            throw SiteException.conflict("仍有文章使用该分类，请先调整文章分类");
        }
    }
    private ArticleCategory fromRow(CategoryPO row) {
        return new ArticleCategory(row.getId(), row.getName(), row.getSlug(), row.getSortOrder());
    }
    private CategoryPO toRow(ArticleCategory category) {
        var row = new CategoryPO();
        row.setId(category.id());
        row.setName(category.name());
        row.setSlug(category.slug());
        row.setSortOrder(category.sortOrder());
        return row;
    }
}
