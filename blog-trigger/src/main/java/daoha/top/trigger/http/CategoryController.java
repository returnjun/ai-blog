package daoha.top.trigger.http;

import daoha.top.api.ICategoryService;
import daoha.top.api.dto.CategoryDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.content.model.entity.ArticleCategory;
import daoha.top.domain.content.service.CategoryService;
import daoha.top.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 访客读取有公开文章的分类，管理入口受统一管理员会话鉴权保护。 */
@RestController
@RequestMapping("/api/v1")
public class CategoryController implements ICategoryService {
    private final CategoryService categories;
    private final AdminSession session;

    public CategoryController(CategoryService categories, AdminSession session) {
        this.categories = categories;
        this.session = session;
    }

    @Override @GetMapping("/categories")
    public Response<List<CategoryDTO>> publicCategories() {
        return ok(categories.list(true).stream().map(this::dto).toList());
    }

    @Override @GetMapping("/admin/categories")
    public Response<List<CategoryDTO>> allCategories() {
        return ok(categories.list(false).stream().map(this::dto).toList());
    }

    @Override @PostMapping("/admin/categories")
    public Response<CategoryDTO> create(@RequestBody CategoryDTO input) {
        return ok(dto(categories.save(session.currentId(), null, input.name(), input.slug(), input.sortOrder())));
    }

    @Override @PutMapping("/admin/categories/{id}")
    public Response<CategoryDTO> update(@PathVariable("id") long id, @RequestBody CategoryDTO input) {
        return ok(dto(categories.save(session.currentId(), id, input.name(), input.slug(), input.sortOrder())));
    }

    @Override @DeleteMapping("/admin/categories/{id}")
    public Response<Void> delete(@PathVariable("id") long id) {
        categories.delete(session.currentId(), id);
        return ok(null);
    }

    private CategoryDTO dto(ArticleCategory row) { return new CategoryDTO(row.id(), row.name(), row.slug(), row.sortOrder()); }
    private <T> Response<T> ok(T body) { return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), body); }
}
