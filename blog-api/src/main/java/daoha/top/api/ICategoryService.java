package daoha.top.api;

import daoha.top.api.dto.CategoryDTO;
import daoha.top.api.response.Response;
import java.util.List;

/** 访客主题导航与后台分类管理。 */
public interface ICategoryService {
    Response<List<CategoryDTO>> publicCategories();
    Response<List<CategoryDTO>> allCategories();
    Response<CategoryDTO> create(CategoryDTO input);
    Response<CategoryDTO> update(long id, CategoryDTO input);
    Response<Void> delete(long id);
}
