package daoha.top.api.dto;

/** 分类使用路径 ID 定位，创建和编辑请求中的 id 不参与写入。 */
public record CategoryDTO(Long id, String name, String slug, Integer sortOrder) {}
